// Tools for DeepSeek Agent on Android
const { exec } = require('child_process');
const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');

const definitions = [
  { type: 'function', function: { name: 'exec', description: 'Run a shell command', parameters: { type: 'object', properties: { cmd: { type: 'string' }, timeout: { type: 'number' } }, required: ['cmd'] } } },
  { type: 'function', function: { name: 'read_file', description: 'Read a file', parameters: { type: 'object', properties: { path: { type: 'string' } }, required: ['path'] } } },
  { type: 'function', function: { name: 'write_file', description: 'Write a file', parameters: { type: 'object', properties: { path: { type: 'string' }, content: { type: 'string' } }, required: ['path', 'content'] } } },
  { type: 'function', function: { name: 'list_dir', description: 'List directory', parameters: { type: 'object', properties: { path: { type: 'string' } }, required: ['path'] } } },
  { type: 'function', function: { name: 'http_request', description: 'Make HTTP request', parameters: { type: 'object', properties: { url: { type: 'string' }, method: { type: 'string', enum: ['GET','POST'] } }, required: ['url'] } } },
];

async function execute(name, args) {
  switch (name) {
    case 'exec': return await runShell(args.cmd, args.timeout || 30);
    case 'read_file': return readFile(args.path);
    case 'write_file': return writeFile(args.path, args.content);
    case 'list_dir': return listDir(args.path);
    case 'http_request': return await httpReq(args.url, args.method || 'GET');
    default: return { error: 'unknown tool: ' + name };
  }
}

function runShell(cmd, timeout) {
  return new Promise(resolve => {
    exec(cmd, { timeout: timeout * 1000, maxBuffer: 1024*1024 }, (err, stdout, stderr) => {
      resolve({ stdout: (stdout||'').slice(0,10000), stderr: (stderr||'').slice(0,5000), code: err ? 1 : 0 });
    });
  });
}

function readFile(filePath) { try {
  const c = fs.readFileSync(path.resolve(filePath), 'utf-8');
  return { content: c.slice(0,50000) };
} catch(e) { return { error: e.message }; }}

function writeFile(filePath, content) { try {
  const p = path.resolve(filePath);
  fs.mkdirSync(path.dirname(p), { recursive: true });
  fs.writeFileSync(p, content, 'utf-8');
  return { success: true, bytes: content.length };
} catch(e) { return { error: e.message }; }}

function listDir(dirPath) { try {
  const items = fs.readdirSync(path.resolve(dirPath), { withFileTypes: true });
  return { files: items.map(i => ({ name: i.name, type: i.isDirectory() ? 'dir' : 'file' })) };
} catch(e) { return { error: e.message }; }}

function httpReq(url, method) {
  return new Promise(resolve => {
    const u = new URL(url);
    const mod = u.protocol === 'https:' ? https : http;
    const r = mod.request(u, { method, timeout: 15000 }, res => {
      let d = ''; res.on('data', c => d += c);
      res.on('end', () => resolve({ status: res.statusCode, body: d.slice(0,10000) }));
    });
    r.on('error', e => resolve({ error: e.message }));
    r.end();
  });
}

module.exports = { definitions, execute };
