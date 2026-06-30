import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

export default defineConfig(({ command }) => ({
  plugins: [vue()],
  server:
    command === "serve"
      ? {
          port: 5173,
          proxy: {
            "/api": {
              target: process.env.VITE_API_PROXY_TARGET || "http://localhost:8123",
              changeOrigin: true,
            },
          },
        }
      : undefined,
}));
