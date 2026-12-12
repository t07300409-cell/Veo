/**
 * Velo Bridge — бессерверный облачный ретранслятор для приложения Velo.
 *
 * Реализует протокол VLESS поверх WebSocket на Cloudflare Workers
 * (работает на бесплатном тарифе: 100 000 запросов в сутки).
 * TCP-трафик открывается через API cloudflare:sockets (connect()).
 *
 * Развёртывание:
 *   • Автоматически — из приложения Velo: вставить API-токен и нажать
 *     «Настроить автоматически» (UUID передаётся привязкой VELO_UUID).
 *   • Вручную — dash.cloudflare.com → Workers & Pages → Create Worker:
 *     вставить этот скрипт, добавить переменную VELO_UUID (тип Text)
 *     со значением UUID из приложения Velo (экран «Мост» → «Готовая ссылка»).
 */

import { connect } from "cloudflare:sockets";

const WS_PATH = "/velo";
const FALLBACK_UUID = "00000000-0000-0000-0000-000000000000";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // Точка проверки доступности (используется приложением)
    if (url.pathname === "/check") {
      return new Response("velo-bridge ok\n", {
        status: 200,
        headers: { "content-type": "text/plain; charset=utf-8" },
      });
    }

    // Защита от сканирования: на прочие пути отвечаем нейтрально
    if (url.pathname !== WS_PATH) {
      return new Response("velo bridge is running\n", { status: 200 });
    }

    const upgradeHeader = request.headers.get("Upgrade") || "";
    if (upgradeHeader.toLowerCase() !== "websocket") {
      return new Response("WebSocket upgrade required", { status: 426 });
    }

    const uuid =
      (env && typeof env.VELO_UUID === "string" && env.VELO_UUID.trim()) || FALLBACK_UUID;

    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];

    // 0-RTT: sing-box может передать начало VLESS-заголовка в заголовке рукопожатия
    const earlyData = decodeEarlyData(request.headers.get("sec-websocket-protocol") || "");

    handleVless(server, uuid, earlyData).catch(() => {
      try { server.close(1011, "velo error"); } catch (_) { /* already closed */ }
    });

    return new Response(null, { status: 101, webSocket: client });
  },
};

function decodeEarlyData(header) {
  try {
    const segment = header.split(",")[0].trim();
    if (!segment) return new Uint8Array(0);
    const b64 = segment.replace(/-/g, "+").replace(/_/g, "/");
    const padded = b64 + "===".slice((b64.length + 3) % 4);
    const bin = atob(padded);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  } catch (_) {
    return new Uint8Array(0);
  }
}

async function handleVless(serverSocket, uuid, initialData) {
  serverSocket.accept();

  const textDecoder = new TextDecoder();
  let buffer = initialData && initialData.length > 0 ? initialData : new Uint8Array(0);
  let pos = 0;
  let headerDone = false;
  let upstream = null;
  let upstreamWriter = null;
  let closed = false;

  const closeClient = () => {
    if (closed) return;
    closed = true;
    try { serverSocket.close(); } catch (_) { /* ignore */ }
  };
  const closeUpstream = () => {
    try { if (upstream) upstream.close(); } catch (_) { /* ignore */ }
  };

  serverSocket.addEventListener("message", (event) => {
    if (closed) return;
    const chunk = event.data instanceof ArrayBuffer ? new Uint8Array(event.data) : event.data;
    if (!headerDone) {
      const merged = new Uint8Array(buffer.length + chunk.byteLength);
      merged.set(buffer);
      merged.set(chunk, buffer.length);
      buffer = merged;
      tryParseHeader();
    } else if (upstreamWriter) {
      upstreamWriter.write(chunk).catch(() => {
        closeUpstream();
        closeClient();
      });
    }
  });
  serverSocket.addEventListener("close", () => closeUpstream());
  serverSocket.addEventListener("error", () => closeUpstream());

  if (buffer.length > 0) tryParseHeader();

  function need(n) {
    if (buffer.length < pos + n) throw { incomplete: true };
  }

  async function tryParseHeader() {
    const startPos = pos;
    try {
      need(1);
      const version = buffer[pos++];
      need(16);
      const userUuid = formatUuid(buffer.subarray(pos, pos + 16));
      pos += 16;
      need(1);
      const addonLength = buffer[pos++];
      need(addonLength);
      pos += addonLength; // addons (flow) — не используются
      need(1);
      const command = buffer[pos++];
      need(1);
      const addressType = buffer[pos++];

      let host;
      if (addressType === 1) {
        need(4);
        host = Array.from(buffer.subarray(pos, pos + 4)).join(".");
        pos += 4;
      } else if (addressType === 2) {
        need(1);
        const length = buffer[pos++];
        need(length);
        host = textDecoder.decode(buffer.subarray(pos, pos + length));
        pos += length;
      } else if (addressType === 3) {
        need(16);
        host = formatIpv6(buffer.subarray(pos, pos + 16));
        pos += 16;
      } else {
        throw new Error("неизвестный тип адреса: " + addressType);
      }

      need(2);
      const port = buffer[pos] * 256 + buffer[pos + 1];
      pos += 2;

      headerDone = true;

      if (version !== 0) throw new Error("неподдерживаемая версия VLESS");
      if (userUuid.toLowerCase() !== uuid.toLowerCase()) {
        throw new Error("аутентификация не пройдена");
      }
      if (command !== 1) {
        // 2 = UDP, 3 = MUX — мост поддерживает только TCP (его достаточно
        // для HTTPS-трафика нейросетей; QUIC к мосту не маршрутизируется)
        throw new Error("команда не поддерживается: " + command);
      }

      const leftover =
        buffer.length > pos ? buffer.subarray(pos) : new Uint8Array(0);
      buffer = new Uint8Array(0);
      pos = 0;

      const socket = connect({ hostname: host, port });
      upstream = socket;
      await socket.opened;

      // Ответ VLESS: версия 0, длина дополнений 0 — затем данные
      serverSocket.send(new Uint8Array([0, 0]));

      upstreamWriter = socket.writable.getWriter();
      if (leftover.byteLength > 0) {
        await upstreamWriter.write(leftover);
      }
      pump(socket, serverSocket);
    } catch (error) {
      if (error && error.incomplete) {
        pos = startPos; // ждём продолжение заголовка в следующем пакете
        return;
      }
      closeUpstream();
      closeClient();
    }
  }

  async function pump(socket, client) {
    const reader = socket.readable.getReader();
    try {
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        if (value && value.byteLength > 0) {
          try {
            client.send(value);
          } catch (_) {
            break;
          }
        }
      }
    } catch (_) { /* upstream closed */ }
    try { reader.releaseLock(); } catch (_) { /* ignore */ }
    try { client.close(1000, "upstream done"); } catch (_) { /* ignore */ }
  }
}

function formatUuid(bytes) {
  const hex = Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
  return (
    hex.slice(0, 8) + "-" + hex.slice(8, 12) + "-" + hex.slice(12, 16) + "-" +
    hex.slice(16, 20) + "-" + hex.slice(20)
  );
}

function formatIpv6(bytes) {
  const groups = [];
  for (let i = 0; i < 16; i += 2) {
    groups.push(((bytes[i] << 8) | bytes[i + 1]).toString(16));
  }
  return groups.join(":");
}
