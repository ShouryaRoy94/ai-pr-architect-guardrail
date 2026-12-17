const fs = require('node:fs');
const path = require('node:path');

const apiBaseUrl = process.env.API_BASE_URL || 'http://localhost:8080/api/reviews';
const parsedUrl = new URL(apiBaseUrl);

if (parsedUrl.protocol !== 'http:' && parsedUrl.protocol !== 'https:') {
  throw new Error('API_BASE_URL must use http or https.');
}

const config = `window.__GUARDRAIL_CONFIG__ = ${JSON.stringify({
  apiBaseUrl: parsedUrl.toString().replace(/\/$/, '')
})};\n`;
const outputPath = path.resolve(
  __dirname,
  '../dist/review-dashboard-ui/browser/runtime-config.js'
);

fs.writeFileSync(outputPath, config);
