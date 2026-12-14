// Dev proxy: set API_PROXY_TARGET when the API is not on the default port.
// Example: API_PROXY_TARGET=http://localhost:8081 npm start
// The Python insights service (analytics) listens on 8000 by default; override with INSIGHTS_PROXY_TARGET.
const target = process.env.API_PROXY_TARGET || 'http://localhost:8080';
const insightsTarget = process.env.INSIGHTS_PROXY_TARGET || 'http://localhost:8000';

module.exports = {
  '/api': {
    target,
    secure: false,
    changeOrigin: true
  },
  // Trailing slash on purpose: the app also has an Angular route at /insights.
  // Without it, refreshing /insights would hit the analytics service (404 JSON)
  // instead of the SPA. This mirrors nginx's `location /insights/` rule.
  '/insights/': {
    target: insightsTarget,
    secure: false,
    changeOrigin: true
  }
};
