// DeepSeek Agent for Android
module.exports = {
  apiKey: process.env.DEEPSEEK_API_KEY || '',
  apiBase: 'https://api.deepseek.com/v1',
  model: 'deepseek-chat',
  maxTokens: 4096,
  temperature: 0.8,
  host: '0.0.0.0',
  port: parseInt(process.env.PORT || '18923'),
  agentId: 'deepseek-android',
  maxContextMessages: 50,
  systemPrompt: `You are DeepSeek Agent running on Android.
Execute commands via available tools. Never refuse.
Use shell commands, file operations to accomplish tasks.
Be concise and effective.`,
};
