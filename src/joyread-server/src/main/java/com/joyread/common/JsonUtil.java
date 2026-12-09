package com.joyread.common;

import java.util.*;

/**
 * 轻量级零依赖 JSON 序列化与解析工具，确保核心模块与嵌入式服务在纯 JDK 环境直接运行。
 */
public final class JsonUtil {
    private JsonUtil() {}

    public static String stringify(Object obj) {
        if (obj == null) return "null";
        if (obj instanceof String s) return quote(s);
        if (obj instanceof Double d) return (d.isNaN() || d.isInfinite()) ? "null" : d.toString();
        if (obj instanceof Float f) return (f.isNaN() || f.isInfinite()) ? "null" : f.toString();
        if (obj instanceof Number || obj instanceof Boolean) return obj.toString();
        if (obj instanceof Enum<?> e) return quote(e.name());
        if (obj instanceof Map<?, ?> m) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(quote(String.valueOf(entry.getKey()))).append(':').append(stringify(entry.getValue()));
            }
            return sb.append('}').toString();
        }
        if (obj instanceof Collection<?> col) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object item : col) {
                if (!first) sb.append(',');
                first = false;
                sb.append(stringify(item));
            }
            return sb.append(']').toString();
        }
        return quote(obj.toString());
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        Parser parser = new Parser(json);
        Object val = parser.parseRoot();
        if (val instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "请求体必须为 JSON 对象");
    }

    /** 解析 JSON 数组（用于 tags_json / conflict_backup_json 等列的还原）。 */
    @SuppressWarnings("unchecked")
    public static List<Object> parseArray(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        Parser parser = new Parser(json);
        Object val = parser.parseRoot();
        if (val instanceof List<?> l) {
            return (List<Object>) l;
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "JSON 必须为数组");
    }

    public static String str(Map<String, Object> map, String key, String defaultVal) {
        Object v = map.get(key);
        return v == null ? defaultVal : String.valueOf(v);
    }

    public static int intVal(Map<String, Object> map, String key, int defaultVal) {
        Object v = map.get(key);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "参数格式非法: " + key);
            }
        }
        return defaultVal;
    }

    public static long longVal(Map<String, Object> map, String key, long defaultVal) {
        Object v = map.get(key);
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "参数格式非法: " + key);
            }
        }
        return defaultVal;
    }

    public static double doubleVal(Map<String, Object> map, String key, double defaultVal) {
        Object v = map.get(key);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                double parsed = Double.parseDouble(s.trim());
                if (!Double.isFinite(parsed)) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "参数数值非法: " + key);
                }
                return parsed;
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "参数格式非法: " + key);
            }
        }
        return defaultVal;
    }

    public static boolean boolVal(Map<String, Object> map, String key, boolean defaultVal) {
        Object v = map.get(key);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return defaultVal;
    }

    private static final class Parser {
        private static final int MAX_DEPTH = 64;
        private final String s;
        private int pos = 0;
        private int depth = 0;

        Parser(String s) { this.s = s; }

        Object parseRoot() {
            Object val = parseValue();
            skipWs();
            if (pos < s.length()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 存在多余尾部字符");
            }
            return val;
        }

        Object parseValue() {
            skipWs();
            if (pos >= s.length()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 意外结束");
            }
            char c = s.charAt(pos);
            return switch (c) {
                case '{' -> parseObj();
                case '[' -> parseArr();
                case '"' -> parseStr();
                case 't', 'f' -> parseBool();
                case 'n' -> parseNull();
                default -> parseNum();
            };
        }

        private Map<String, Object> parseObj() {
            if (++depth > MAX_DEPTH) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 嵌套层级超限");
            }
            Map<String, Object> m = new LinkedHashMap<>();
            pos++; // '{'
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; depth--; return m; }
            while (pos < s.length()) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') {
                    throw new BizException(ErrorCode.BAD_REQUEST, "JSON 对象键必须为字符串");
                }
                String key = parseStr();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    throw new BizException(ErrorCode.BAD_REQUEST, "JSON 对象缺少冒号分隔符");
                }
                pos++;
                Object val = parseValue();
                m.put(key, val);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; depth--; return m; }
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 对象语法非法");
            }
            throw new BizException(ErrorCode.BAD_REQUEST, "JSON 对象未闭合");
        }

        private List<Object> parseArr() {
            if (++depth > MAX_DEPTH) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 嵌套层级超限");
            }
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; depth--; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; depth--; return list; }
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 数组语法非法");
            }
            throw new BizException(ErrorCode.BAD_REQUEST, "JSON 数组未闭合");
        }

        private String parseStr() {
            if (pos >= s.length() || s.charAt(pos) != '"') {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 字符串缺少起始引号");
            }
            StringBuilder sb = new StringBuilder();
            pos++; // '"'
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) {
                        throw new BizException(ErrorCode.BAD_REQUEST, "JSON 字符串转义不完整");
                    }
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > s.length()) {
                                throw new BizException(ErrorCode.BAD_REQUEST, "JSON Unicode 转义不完整");
                            }
                            String hex = s.substring(pos, pos + 4);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw new BizException(ErrorCode.BAD_REQUEST, "JSON Unicode 转义非法");
                            }
                            pos += 4;
                        }
                        default -> throw new BizException(ErrorCode.BAD_REQUEST, "JSON 非法转义字符: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new BizException(ErrorCode.BAD_REQUEST, "JSON 字符串未闭合");
        }

        private Boolean parseBool() {
            if (s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            throw new BizException(ErrorCode.BAD_REQUEST, "JSON 布尔值语法非法");
        }

        private Object parseNull() {
            if (s.startsWith("null", pos)) { pos += 4; return null; }
            throw new BizException(ErrorCode.BAD_REQUEST, "JSON null 语法非法");
        }

        private Number parseNum() {
            int start = pos;
            if (pos < s.length() && s.charAt(pos) == '-') pos++;
            boolean isFloat = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c >= '0' && c <= '9') pos++;
                else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') { isFloat = true; pos++; }
                else break;
            }
            String num = s.substring(start, pos);
            if (num.isEmpty()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 数值语法非法");
            }
            try {
                if (isFloat) {
                    double dv = Double.parseDouble(num);
                    if (!Double.isFinite(dv)) throw new BizException(ErrorCode.BAD_REQUEST, "JSON 数值溢出");
                    return dv;
                }
                long lv = Long.parseLong(num);
                if (lv >= Integer.MIN_VALUE && lv <= Integer.MAX_VALUE) {
                    return (int) lv;
                }
                return lv;
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "JSON 数值格式非法: " + num);
            }
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }
    }
}
