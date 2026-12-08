import axios, { type AxiosInstance, type InternalAxiosRequestConfig } from 'axios';

const API_BASE = '/api/v1';

export interface ApiEnvelope<T> {
  code: number;
  message: string;
  data: T;
  traceId: string;
  timestamp: number;
}

let refreshPromise: Promise<string | null> | null = null;

function clearAuthTokens(): void {
  localStorage.removeItem('joyread_access_token');
  localStorage.removeItem('joyread_refresh_token');
}

async function refreshAccessTokenSingleFlight(): Promise<string | null> {
  if (refreshPromise) return refreshPromise;
  const rt = localStorage.getItem('joyread_refresh_token');
  if (!rt) {
    clearAuthTokens();
    return null;
  }
  refreshPromise = (async () => {
    try {
      const r = await axios.post<ApiEnvelope<{ accessToken: string; refreshToken: string }>>(
        `${API_BASE}/auth/refresh`,
        { refreshToken: rt }
      );
      if (r.data.code === 200 && r.data.data?.accessToken) {
        localStorage.setItem('joyread_access_token', r.data.data.accessToken);
        if (r.data.data.refreshToken) {
          localStorage.setItem('joyread_refresh_token', r.data.data.refreshToken);
        }
        return r.data.data.accessToken;
      }
      clearAuthTokens();
      return null;
    } catch {
      clearAuthTokens();
      return null;
    } finally {
      refreshPromise = null;
    }
  })();
  return refreshPromise;
}

/**
 * 封装 Axios 客户端：自动注入 Bearer Token，拦截 40101 执行单飞无感 RefreshToken 轮换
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
        const newToken = await refreshAccessTokenSingleFlight();
        if (newToken) {
          original.headers.Authorization = `Bearer ${newToken}`;
          return client(original);
        }
      }
      if (code === 40102 || code === 40302) {
        clearAuthTokens();
      }
      return Promise.reject(error);
    }
  );
  return client;
}

/**
 * Fetch ReadableStream SSE 解析器（用于 AI 伴读打字机流式输出，支持 40101 无感续期与非 200 错误降级）
 */
export async function streamAiCompanion(
  payload: Record<string, unknown>,
  onEvent: (event: string, data: Record<string, unknown>) => void
): Promise<void> {
  const doFetch = (token: string) =>
    fetch(`${API_BASE}/ai/chat/stream`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify(payload),
    });

  let resp = await doFetch(localStorage.getItem('joyread_access_token') || '');
  if (resp.status === 401) {
    let errCode = 0;
    try {
      const errJson = await resp.clone().json();
      errCode = errJson?.code ?? 0;
    } catch {
      // ignore non-json
    }
    if (errCode === 40101) {
      const newToken = await refreshAccessTokenSingleFlight();
      if (newToken) {
        resp = await doFetch(newToken);
      }
    }
  }

  if (!resp.ok) {
    let errData: Record<string, unknown> = { code: resp.status, message: `AI 请求失败 (HTTP ${resp.status})` };
    try {
      const parsed = await resp.json();
      if (parsed && typeof parsed === 'object') {
        errData = { code: parsed.code ?? resp.status, message: parsed.message ?? errData.message };
      }
    } catch {
      // ignore
    }
    onEvent('error', errData);
    return;
  }

  if (!resp.body) return;
  const reader = resp.body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n');
    const frames = buffer.split('\n\n');
    buffer = frames.pop() ?? '';
    for (const frame of frames) {
      const parsed = parseSseFrame(frame);
      if (parsed) onEvent(parsed.event, parsed.data);
    }
  }
  buffer += decoder.decode().replace(/\r\n/g, '\n');
  if (buffer.trim()) {
    for (const frame of buffer.split('\n\n')) {
      const parsed = parseSseFrame(frame);
      if (parsed) onEvent(parsed.event, parsed.data);
    }
  }
}

export function parseSseFrame(frame: string): { event: string; data: Record<string, unknown> } | null {
  let event = 'message';
  const dataLines: string[] = [];
  for (const line of frame.replace(/\r\n/g, '\n').split('\n')) {
    if (line.startsWith('event:')) event = line.slice(6).trim();
    else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim());
  }
  if (dataLines.length === 0) return null;
  const dataStr = dataLines.join('\n');
  try {
    const parsed = JSON.parse(dataStr);
    return { event, data: (parsed && typeof parsed === 'object') ? parsed : { value: parsed } };
  } catch {
    return { event, data: { content: dataStr } };
  }
}

export const http = createHttpClient();
