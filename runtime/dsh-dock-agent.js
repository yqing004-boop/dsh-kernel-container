// DSH Dock 本地代理：给 App 提供 token 与健康信息
// 监听 127.0.0.1:3081（容器 host 网络，手机本地可直接访问）
const http = require("http");
const fs = require("fs");
const { execSync } = require("child_process");

const PORT = 3081;
const ENGINE_PORT = 3080;

function readToken() {
  try {
    const journal = execSync("journalctl -u dsh --no-pager -n 500 2>/dev/null", { encoding: "utf8" });
    const m = [...journal.matchAll(/token=([A-Za-z0-9_\-]+)/g)];
    return m.length ? m[m.length - 1][1] : null;
  } catch { return null; }
}

function probeOnce(token) {
  return new Promise((resolve) => {
    const t0 = Date.now();
    const req = http.request(
      { host: "127.0.0.1", port: ENGINE_PORT, path: token ? `/?token=${encodeURIComponent(token)}` : "/", method: "GET", timeout: 1500 },
      (res) => {
        const loc = res.headers.location || "";
        const m = loc.match(/token=([A-Za-z0-9_\-]+)/);
        res.resume();
        resolve({ ok: true, status: res.statusCode, ms: Date.now() - t0, tokenFromRedirect: m ? m[1] : null });
      }
    );
    req.on("timeout", () => { req.destroy(); resolve({ ok: false, error: "timeout", ms: Date.now() - t0 }); });
    req.on("error", (e) => resolve({ ok: false, error: e.code || e.message, ms: Date.now() - t0 }));
    req.end();
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, "http://127.0.0.1");
  res.setHeader("Content-Type", "application/json; charset=utf-8");

  if (url.pathname === "/token") {
    const token = readToken();
    res.end(JSON.stringify({ token, url: token ? `http://127.0.0.1:${ENGINE_PORT}/?token=${token}` : null }));
    return;
  }
  if (url.pathname === "/health") {
    const t = url.searchParams.get("token") || readToken();
    const p = await probeOnce(t);
    res.end(JSON.stringify(p));
    return;
  }
  if (url.pathname === "/info") {
    let version = null;
    try { version = execSync("dsh --version 2>/dev/null", { encoding: "utf8" }).trim(); } catch {}
    res.end(JSON.stringify({ version, enginePort: ENGINE_PORT, node: process.version }));
    return;
  }
  res.statusCode = 404;
  res.end(JSON.stringify({ error: "not found" }));
});

server.listen(PORT, "127.0.0.1", () => console.log("dsh-dock agent listening on 127.0.0.1:" + PORT));
