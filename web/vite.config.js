import { defineConfig } from "vite";

const ghm = {
  "/ghm": {
    target: "https://ghmplatform-production.up.railway.app",
    changeOrigin: true,
    rewrite: (path) => path.replace(/^\/ghm/, ""),
  },
};

export default defineConfig({
  base: "./",
  build: { target: "esnext", chunkSizeWarningLimit: 4000 },
  worker: { format: "es" },
  optimizeDeps: { exclude: ["mupdf"] },
  server: { proxy: ghm },
  preview: { proxy: ghm },
});
