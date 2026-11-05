// Dev proxy: set API_PROXY_TARGET when the API is not on the default port.
// Example: API_PROXY_TARGET=http://localhost:8081 npm start
const target = process.env.API_PROXY_TARGET || 'http://localhost:8080';

module.exports = {
  '/api': {
    target,
    secure: false,
    changeOrigin: true
  }
};
