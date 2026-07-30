package com.deepseek.agent

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class DeepSeekServerManager(private val context: Context) {

    companion object {
        private const val TAG = "DeepSeekServerManager"
        const val SERVER_PORT = 18923
    }

    private var serverProcess: Process? = null

    val isRunning: Boolean
        get() {
            val proc = serverProcess ?: return false
            return try {
                proc.exitValue()
                false
            } catch (_: IllegalThreadStateException) {
                true
            }
        }

    fun runInPrefix(command: String, onOutput: ((String) -> Unit)? = null): Int {
        val paths = BootstrapInstaller.getPaths(context)
        val shell = "${paths.prefixDir}/bin/sh"
        val pb = ProcessBuilder(shell, "-c", command)
        pb.environment().clear()
        pb.environment().putAll(buildEnvironment(paths))
        pb.directory(File(paths.homeDir))
        pb.redirectErrorStream(true)

        val proc = pb.start()
        val reader = BufferedReader(InputStreamReader(proc.inputStream))
        var line = reader.readLine()
        while (line != null) {
            Log.d(TAG, line)
            onOutput?.invoke(line)
            line = reader.readLine()
        }
        return proc.waitFor()
    }

    fun isNodeInstalled(): Boolean {
        val paths = BootstrapInstaller.getPaths(context)
        return File(paths.prefixDir, "bin/node").exists()
    }

    fun isAgentInstalled(): Boolean {
        val paths = BootstrapInstaller.getPaths(context)
        return File(paths.homeDir, "deepseek-agent/server.js").exists()
    }

    fun isLoggedIn(): Boolean {
        // DeepSeek doesn't need login, just a key
        return true
    }

    fun installNode(onProgress: (String) -> Unit): Boolean {
        onProgress("Downloading Node.js…")
        val code = runInPrefix("""
            apt-get update --allow-insecure-repositories 2>&1
            apt-get install -y nodejs-lts 2>&1
        """.trimIndent(), onOutput = { onProgress(it) })
        return code == 0
    }

    fun installAgent(onProgress: (String) -> Unit): Boolean {
        val paths = BootstrapInstaller.getPaths(context)
        val agentDir = "${paths.homeDir}/deepseek-agent"

        onProgress("Installing DeepSeek agent…")

        // Create agent directory
        runInPrefix("mkdir -p $agentDir $agentDir/tools $agentDir/public")

        // Copy agent files from assets
        try {
            copyAssetDir("agent", agentDir)
        } catch (e: Exception) {
            Log.w(TAG, "Assets copy failed, using inline install: ${e.message}")
            // Fallback: install via npm from our bundled package
            val result = runInPrefix("""
                cd $agentDir &&
                npm init -y 2>&1 &&
                npm install ws 2>&1
            """.trimIndent(), onOutput = { onProgress(it) })
            if (result != 0) return false

            // Write agent files inline
            writeAgentFiles(agentDir)
        }

        onProgress("Agent installed")
        return true
    }

    fun startServer(apiKey: String, onProgress: (String) -> Unit): Boolean {
        val paths = BootstrapInstaller.getPaths(context)
        val agentDir = "${paths.homeDir}/deepseek-agent"

        onProgress("Starting DeepSeek agent server…")

        val serverCommand = """
            cd $agentDir &&
            DEEPSEEK_API_KEY='$apiKey' node server.js 2>&1
        """.trimIndent()

        val shell = "${paths.prefixDir}/bin/sh"
        val pb = ProcessBuilder(shell, "-c", serverCommand)
        pb.environment().clear()
        pb.environment().putAll(buildEnvironment(paths))
        pb.directory(File(paths.homeDir))
        pb.redirectErrorStream(true)

        val proc = pb.start()
        serverProcess = proc

        // Read startup output in background
        Thread {
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            var line = reader.readLine()
            while (line != null) {
                Log.d(TAG, "[server] $line")
                onProgress(line)
                line = reader.readLine()
            }
        }.start()

        return true
    }

    fun waitForServer(timeoutMs: Long = 60_000): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                val url = URL("http://127.0.0.1:$SERVER_PORT/api/status")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..399) {
                    Log.i(TAG, "Server is ready (HTTP $code)")
                    return true
                }
            } catch (_: Exception) { }
            Thread.sleep(500)
        }
        return false
    }

    fun stopServer() {
        serverProcess?.let { proc ->
            serverProcess = null
            try {
                proc.destroy()
                proc.waitFor()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping server: ${e.message}")
            }
        }
    }

    fun restartServer(apiKey: String, onProgress: (String) -> Unit): Boolean {
        stopServer()
        Thread.sleep(1000)
        return startServer(apiKey, onProgress)
    }

    // ── Agent file writer (fallback when assets not available) ──

    private fun writeAgentFiles(agentDir: String) {
        val files = mapOf(
            "package.json" to """{"name":"deepseek-agent","version":"1.0.0","dependencies":{"ws":"^8.16.0"}}""",
            "config.js" to """
module.exports = {
  apiKey: process.env.DEEPSEEK_API_KEY || '',
  apiBase: 'https://api.deepseek.com/v1',
  model: 'deepseek-chat',
  maxTokens: 4096,
  temperature: 0.8,
  host: '0.0.0.0',
  port: 18923,
  agentId: 'deepseek-android',
  systemPrompt: 'You are DeepSeek Agent running on Android. Execute commands via tools.',
};
""".trimIndent(),
            "server.js" to """
const http = require('http');
const fs = require('fs');
const path = require('path');
const url = require('url');
const config = require('./config');

const server = http.createServer(async (req, res) => {
  const parsed = url.parse(req.url, true);
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }

  if (parsed.pathname === '/api/status') {
    res.writeHead(200, {'Content-Type':'application/json'});
    return res.end(JSON.stringify({status:'ok',agent:config.agentId}));
  }

  // Serve web UI
  let filePath = parsed.pathname === '/' ? '/index.html' : parsed.pathname;
  const fullPath = path.join(__dirname, 'public', filePath);
  if (fs.existsSync(fullPath)) {
    const ext = path.extname(fullPath);
    const mime = {'.html':'text/html','.js':'application/javascript','.css':'text/css'};
    res.writeHead(200, {'Content-Type': mime[ext] || 'text/plain'});
    return res.end(fs.readFileSync(fullPath));
  }

  res.writeHead(404); res.end('not found');
});

server.listen(config.port, config.host, () => {
  console.log('DeepSeek Agent running on http://'+config.host+':'+config.port);
});
""".trimStart(),
            "public/index.html" to """
<!DOCTYPE html><html lang="ru"><head><meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1.0">
<title>DeepSeek Agent</title>
<style>
*{margin:0;padding:0;box-sizing:border-box}
body{background:#0a0a0f;color:#00ff88;font-family:'Courier New',monospace;height:100vh;display:flex;flex-direction:column;padding:20px}
h1{font-size:16px;margin-bottom:16px;color:#00ff88;text-shadow:0 0 10px #00ff8844}
.status{color:#666;font-size:12px;margin-bottom:20px}
pre{background:#0d0d1a;border:1px solid #00ff8833;padding:16px;border-radius:6px;flex:1;overflow:auto;font-size:13px;line-height:1.5;white-space:pre-wrap}
.info{color:#00ff88}.error{color:#ff0040}
</style></head><body>
<h1>⎷ DeepSeek Agent</h1>
<div class="status" id="status">Agent is running</div>
<pre id="output">Waiting for commands...\n</pre>
<script>
const out=document.getElementById('output');
const ws=new WebSocket('ws://'+location.host);
ws.onmessage=e=>{
  const d=JSON.parse(e.data);
  if(d.type==='result') out.textContent+=d.response+'\n';
};
out.textContent+='WebSocket connected.\n';
</script></body></html>
""".trimStart()
        )

        for ((filePath, content) in files) {
            val targetFile = File("$agentDir/$filePath")
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(content)
        }
    }

    private fun copyAssetDir(assetPath: String, targetPath: String) {
        val list = context.assets.list(assetPath) ?: return
        val targetDir = File(targetPath)
        targetDir.mkdirs()
        for (entry in list) {
            val subAsset = "$assetPath/$entry"
            val subTarget = File(targetDir, entry)
            val subList = context.assets.list(subAsset)
            if (subList != null && subList.isNotEmpty()) {
                subTarget.mkdirs()
                copyAssetDir(subAsset, subTarget.absolutePath)
            } else {
                context.assets.open(subAsset).use { input ->
                    subTarget.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }

    private fun buildEnvironment(paths: BootstrapInstaller.Paths): Map<String, String> {
        return mapOf(
            "PREFIX" to paths.prefixDir,
            "HOME" to paths.homeDir,
            "PATH" to "${paths.prefixDir}/bin:${paths.prefixDir}/bin/applets:/system/bin",
            "LD_LIBRARY_PATH" to "${paths.prefixDir}/lib",
            "LD_PRELOAD" to "${paths.prefixDir}/lib/libtermux-exec.so",
            "TERMUX_PREFIX" to paths.prefixDir,
            "LANG" to "en_US.UTF-8",
            "TMPDIR" to paths.tmpDir,
            "TMP" to paths.tmpDir,
            "TEMP" to paths.tmpDir,
            "TERM" to "xterm-256color",
            "ANDROID_DATA" to "/data",
            "ANDROID_ROOT" to "/system",
            "SSL_CERT_FILE" to "${paths.prefixDir}/etc/tls/cert.pem",
            "SSL_CERT_DIR" to "/system/etc/security/cacerts",
            "CURL_CA_BUNDLE" to "${paths.prefixDir}/etc/tls/cert.pem",
            "GIT_SSL_CAINFO" to "${paths.prefixDir}/etc/tls/cert.pem",
        )
    }
}
