import axios, { type AxiosInstance, type InternalAxiosRequestConfig } from 'axios';

const API_BASE = '/api/v1';

export interface ApiEnvelope<T> {
  code: number;
  message: string;
  data: T;
  traceId: string;
  timestamp: number;
}

/**
 * 封装 Axios 客户端：自动注入 Bearer Token，拦截 40101 执行无感 RefreshToken 轮换
 */
export function createHttpClient(): AxiosInstance {
  const client = axios.create({ baseURL: API_BASE, timeout: 15000 });

  client.interceptors.request.use((config: InternalAxiosRequestConfig) => {
    const token = localStorage.getItem('joyread_access_token');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  client.interceptors.response.use(
    (resp) => resp,
    async (error) => {
      const code = error?.response?.data?.code;
      const original = error?.config;
      if (code === 40101 && original && !original._retried) {
        original._retried = true;
        const rt = localStorage.getItem('joyread_refresh_token');
        if (rt) {
          const r = await axios.post<ApiEnvelope<{ accessToken: string; refreshToken: string }>>(
            `${API_BASE}/auth/refresh`,
            { refreshToken: rt }
          );
          if (r.data.code === 200) {
            localStorage.setItem('joyread_access_token', r.data.data.accessToken);
            localStorage.setItem('joyread_refresh_token', r.data.data.refreshToken);
            original.headers.Authorization = `Bearer ${r.data.data.accessToken}`;
            return client(original);
          }
        }
      }
      if (code === 40102) {
        localStorage.removeItem('joyread_access_token');
        localStorage.removeItem('joyread_refresh_token');
      }
      return Promise.reject(error);
    }
  );
  return client;
}

/**
 * Fetch ReadableStream SSE 解析器（用于 AI 伴读打字机流式输出）
 */
export async function streamAiCompanion(
  payload: Record<string, unknown>,
  onEvent: (event: string, data: Record<string, unknown>) => void
): Promise<void> {
  const token = localStorage.getItem('joyread_access_token') || '';
  const resp = await fetch(`${API_BASE}/ai/chat/stream`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify(payload)
  });
  if (!resp.body) return;
  const reader = resp.body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const frames = buffer.split('\n\n');
    buffer = frames.pop() ?? '';
    for (const frame of frames) {
      const parsed = parseSseFrame(frame);
      if (parsed) onEvent(parsed.event, parsed.data);
    }
  }
}

export function parseSseFrame(frame: string): { event: string; data: Record<string, unknown> } | null {
  let event = 'message';
  let dataStr = '';
  for (const line of frame.split('\n')) {
    if (line.startsWith('event:')) event = line.slice(6).trim();
    else if (line.startsWith('data:')) dataStr += line.slice(5).trim();
  }
  if (!dataStr) return null;
  return { event, data: JSON.parse(dataStr) };
}

export const http = createHttpClient();
