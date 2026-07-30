// server.js — HTTP + WebSocket server for Android
const http = require('http');
const fs = require('fs');
const path = require('path');
const url = require('url');
const WebSocket = require('ws');
const config = require('./config');
const Agent = require('./agent');

let agent;
try { agent = new Agent(); } catch(e) { console.error('Agent init failed:', e.message); }

const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'application/javascript', '.css': 'text/css' };

const server = http.createServer(async (req, res) => {
  const parsed = url.parse(req.url, true);
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }

  if (parsed.pathname === '/api/status' && req.method === 'GET') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    return res.end(JSON.stringify({ status: 'ok', agent: config.agentId }));
  }

  if (parsed.pathname === '/api/command' && req.method === 'POST') {
    let body = '';
    req.on('data', c => body += c);
    req.on('end', async () => {
      try {
        const { command } = JSON.parse(body);
        if (!command || !agent) return res.end(JSON.stringify({ error: 'no agent or command' }));
        const result = await agent.ask(command);
        broadcast({ type: 'result', command, response: result.response, toolCalls: result.toolCalls });
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ ok: true, response: result.response }));
      } catch(e) {
        res.writeHead(400, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ error: e.message }));
      }
    });
    return;
  }

  // Serve static files
  let filePath = parsed.pathname === '/' ? '/index.html' : parsed.pathname;
  const fullPath = path.join(__dirname, 'public', filePath);
  if (fs.existsSync(fullPath) && fs.statSync(fullPath).isFile()) {
    const ext = path.extname(fullPath);
    res.writeHead(200, { 'Content-Type': MIME[ext] || 'text/plain' });
    return res.end(fs.readFileSync(fullPath));
  }

  res.writeHead(404); res.end('not found');
});

// WebSocket
const wss = new WebSocket.Server({ server });
const clients = new Set();

wss.on('connection', (ws) => {
  clients.add(ws);
  ws.send(JSON.stringify({ type: 'connected', agentId: config.agentId }));

  ws.on('message', async (raw) => {
    try {
      const data = JSON.parse(raw);
      if (!data.command || !agent) return;
      const result = await agent.ask(data.command);
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ type: 'result', command: data.command, response: result.response, toolCalls: result.toolCalls }));
      }
    } catch(e) {
      if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ type: 'error', message: e.message }));
    }
  });

  ws.on('close', () => clients.delete(ws));
  ws.on('error', () => clients.delete(ws));
});

function broadcast(data) {
  const msg = JSON.stringify(data);
  for (const ws of clients) {
    if (ws.readyState === WebSocket.OPEN) ws.send(msg);
  }
}

server.listen(config.port, config.host, () => {
  console.log('DeepSeek Agent running on http://' + config.host + ':' + config.port);
});
