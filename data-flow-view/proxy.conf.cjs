module.exports = {
  '/data-flow/**': { target: process.env.DATA_FLOW_TARGET || 'http://127.0.0.1:8081', ws: true, changeOrigin: true }
};
