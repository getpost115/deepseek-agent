// agent.js — DeepSeek agent core for Android
const config = require('./config');
const tools = require('./tools');

class Agent {
  constructor() {
    this.apiKey = config.apiKey;
    this.apiBase = config.apiBase;
    this.model = config.model;
    this.messages = [];
  }

  addMessage(role, content, toolCallId, toolCalls) {
    const msg = { role, content };
    if (toolCallId) msg.tool_call_id = toolCallId;
    if (toolCalls) msg.tool_calls = toolCalls;
    this.messages.push(msg);
    if (this.messages.length > config.maxContextMessages) {
      this.messages = [this.messages[0], ...this.messages.slice(-(config.maxContextMessages - 1))];
    }
  }

  async ask(prompt) {
    if (!this.apiKey) throw new Error('DEEPSEEK_API_KEY not set');

    if (this.messages.length === 0) this.addMessage('system', config.systemPrompt);
    this.addMessage('user', prompt);

    let response = await this.callDeepSeek();
    const msg = response.choices[0].message;
    this.addMessage('assistant', msg.content, null, msg.tool_calls);

    if (msg.tool_calls && msg.tool_calls.length > 0) {
      const results = [];
      for (const tc of msg.tool_calls) {
        const args = JSON.parse(tc.function.arguments);
        const result = await tools.execute(tc.function.name, args);
        results.push({ name: tc.function.name, args, result });
        this.addMessage('tool', JSON.stringify(result), tc.id);
      }
      response = await this.callDeepSeek();
      const finalMsg = response.choices[0].message;
      if (finalMsg.content) this.addMessage('assistant', finalMsg.content);
      return { response: finalMsg.content || '[done]', toolCalls: results };
    }

    return { response: msg.content, toolCalls: null };
  }

  async callDeepSeek() {
    const res = await fetch(`${this.apiBase}/chat/completions`, {
      method: 'POST',
      headers: {
        'Authorization': `Bearer ${this.apiKey}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        model: this.model,
        messages: this.messages,
        tools: tools.definitions,
        tool_choice: 'auto',
        max_tokens: config.maxTokens,
        temperature: config.temperature,
      }),
    });
    if (!res.ok) throw new Error(`DeepSeek API error ${res.status}`);
    return res.json();
  }

  reset() { this.messages = []; }
}

module.exports = Agent;
