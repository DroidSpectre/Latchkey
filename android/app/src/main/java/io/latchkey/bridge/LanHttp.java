package io.latchkey.bridge;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class LanHttp {
    static final int MAX_HEADER_LINE = 4096;
    static final int MAX_HEADERS = 64;
    static final int MAX_HEADER_BYTES = 16384;

    static final class Request {
        final String method;
        final String path;
        final Map<String, String> headers;
        final byte[] body;

        Request(String method, String path, Map<String, String> headers, byte[] body) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
        }

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.US));
        }
    }

    static final class Response {
        final int status;
        final Map<String, String> headers;
        final byte[] body;

        Response(int status, Map<String, String> headers, byte[] body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }
    }

    static final class HttpException extends LanException {
        final int status;

        HttpException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private LanHttp() {
    }

    static final class Head {
        final String method;
        final String path;
        final Map<String, String> headers;

        Head(String method, String path, Map<String, String> headers) {
            this.method = method;
            this.path = path;
            this.headers = headers;
        }
    }

    static Head readHead(InputStream in, OutputStream out, long deadline) throws LanException {
        try {
            String requestLine = line(in, deadline);
            String[] parts = requestLine.split(" ");
            if (parts.length != 3) {
                throw new HttpException(400, "malformed request line");
            }
            String method = parts[0];
            String path = parts[1];
            String version = parts[2];
            if (!"HTTP/1.1".equals(version) && !"HTTP/1.0".equals(version)) {
                throw new HttpException(505, "unsupported HTTP version");
            }
            if (!path.startsWith("/") || path.length() > 256) {
                throw new HttpException(400, "invalid request path");
            }
            Map<String, String> headers = readHeaders(in, deadline);
            if (headers.containsKey("transfer-encoding")) {
                throw new HttpException(501, "transfer encoding is not supported");
            }
            String expect = headers.get("expect");
            if (expect != null) {
                if (!"100-continue".equalsIgnoreCase(expect)) {
                    throw new HttpException(417, "expectation failed");
                }
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                headers.remove("expect");
            }
            return new Head(method, path, headers);
        } catch (HttpException failure) {
            throw failure;
        } catch (EOFException failure) {
            throw new HttpException(408, "connection closed before the request was complete");
        } catch (IOException failure) {
            throw new HttpException(408, "could not read the request");
        }
    }

    static byte[] readBody(InputStream in, Head head, int maxBody, long deadline)
            throws LanException {
        long length = length(head.headers.get("content-length"));
        if (length < 0 || length > maxBody) {
            throw new HttpException(413, "request body is too large");
        }
        if (length == 0) {
            return new byte[0];
        }
        try {
            byte[] body = new byte[(int) length];
            readFully(in, body, deadline);
            return body;
        } catch (HttpException failure) {
            throw failure;
        } catch (EOFException failure) {
            throw new HttpException(408, "connection closed before the request was complete");
        } catch (IOException failure) {
            throw new HttpException(408, "could not read the request");
        }
    }

    static Response readResponse(InputStream in, int maxBody, long deadline) throws LanException {
        try {
            String statusLine = line(in, deadline);
            String[] parts = statusLine.split(" ");
            if (parts.length < 2 || !parts[0].startsWith("HTTP/1.")) {
                throw new HttpException(502, "malformed HTTP response");
            }
            int status;
            try {
                status = Integer.parseInt(parts[1]);
            } catch (NumberFormatException failure) {
                throw new HttpException(502, "malformed HTTP status");
            }
            Map<String, String> headers = readHeaders(in, deadline);
            if (headers.containsKey("transfer-encoding")) {
                throw new HttpException(502, "chunked responses are not supported");
            }
            long length = length(headers.get("content-length"));
            if (length < 0 || length > maxBody) {
                throw new HttpException(502, "response body is too large");
            }
            byte[] body = new byte[(int) length];
            readFully(in, body, deadline);
            return new Response(status, headers, body);
        } catch (HttpException failure) {
            throw failure;
        } catch (EOFException failure) {
            throw new HttpException(502, "peer closed the connection");
        } catch (IOException failure) {
            throw new HttpException(502, "could not read the HTTP response");
        }
    }

    static Map<String, String> readHeaders(InputStream in, long deadline)
            throws LanException, IOException {
        Map<String, String> headers = new HashMap<String, String>();
        int total = 0;
        while (true) {
            String line = line(in, deadline);
            total += line.length() + 2;
            if (total > MAX_HEADER_BYTES) {
                throw new HttpException(431, "request headers are too large");
            }
            if (line.length() == 0) {
                return headers;
            }
            int colon = line.indexOf(':');
            if (colon <= 0 || colon > 64) {
                throw new HttpException(400, "malformed header");
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
            String value = line.substring(colon + 1).trim();
            if (!name.matches("[a-z0-9-]{1,64}") || value.length() > 2048) {
                throw new HttpException(400, "malformed header");
            }
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c < 0x20 && c != '\t' || c == 0x7f) {
                    throw new HttpException(400, "malformed header value");
                }
            }
            if (headers.containsKey(name)) {
                throw new HttpException(400, "duplicate header: " + name);
            }
            if (headers.size() >= MAX_HEADERS) {
                throw new HttpException(431, "too many headers");
            }
            headers.put(name, value);
        }
    }

    static void writeResponse(OutputStream out, int status, byte[] body) throws LanException {
        try {
            byte[] payload = body == null ? new byte[0] : body;
            String headers = "HTTP/1.1 " + status + " " + reason(status) + "\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "X-Content-Type-Options: nosniff\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write(payload);
            out.flush();
        } catch (IOException failure) {
            throw new LanException("could not write the HTTP response", failure);
        }
    }

    static void writeRequest(OutputStream out, String method, String path, String host,
                             Map<String, String> headers, byte[] body) throws LanException {
        try {
            StringBuilder builder = new StringBuilder();
            builder.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            builder.append("Host: ").append(host).append("\r\n");
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                builder.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
            }
            builder.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n");
            builder.append("Connection: close\r\n\r\n");
            out.write(builder.toString().getBytes(StandardCharsets.US_ASCII));
            if (body != null && body.length > 0) {
                out.write(body);
            }
            out.flush();
        } catch (IOException failure) {
            throw new LanException("could not write the HTTP request", failure);
        }
    }

    static String reason(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 400:
                return "Bad Request";
            case 401:
                return "Unauthorized";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            case 408:
                return "Request Timeout";
            case 409:
                return "Conflict";
            case 411:
                return "Length Required";
            case 413:
                return "Payload Too Large";
            case 417:
                return "Expectation Failed";
            case 426:
                return "Upgrade Required";
            case 429:
                return "Too Many Requests";
            case 431:
                return "Request Header Fields Too Large";
            case 500:
                return "Internal Server Error";
            case 501:
                return "Not Implemented";
            case 502:
                return "Bad Gateway";
            case 503:
                return "Service Unavailable";
            case 505:
                return "HTTP Version Not Supported";
            default:
                return "Error";
        }
    }

    private static String line(InputStream in, long deadline) throws IOException, LanException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            if (System.currentTimeMillis() > deadline) {
                throw new HttpException(408, "request deadline exceeded");
            }
            int value = in.read();
            if (value < 0) {
                throw new EOFException();
            }
            if (value == '\n') {
                break;
            }
            if (value == '\r') {
                continue;
            }
            if (out.size() >= MAX_HEADER_LINE) {
                throw new HttpException(431, "header line is too long");
            }
            out.write(value);
        }
        return new String(out.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static void readFully(InputStream in, byte[] out, long deadline)
            throws IOException, LanException {
        int offset = 0;
        while (offset < out.length) {
            if (System.currentTimeMillis() > deadline) {
                throw new HttpException(408, "request deadline exceeded");
            }
            int read = in.read(out, offset, out.length - offset);
            if (read < 0) {
                throw new EOFException();
            }
            offset += read;
        }
    }

    private static long length(String value) throws HttpException {
        if (value == null) {
            return 0;
        }
        if (!value.matches("[0-9]{1,9}")) {
            throw new HttpException(400, "invalid content length");
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException failure) {
            throw new HttpException(400, "invalid content length");
        }
    }
}
