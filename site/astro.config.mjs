import { defineConfig } from "astro/config";

// O endereço oficial do site. SITE_URL só serve para testar com outro.
export default defineConfig({
  site: process.env.SITE_URL || "https://pitdash.app",
  trailingSlash: "never",
  build: { format: "file", inlineStylesheets: "never" },
  devToolbar: { enabled: false },
  // A proteção do site só aceita scripts em arquivo, nunca embutidos na página.
  vite: { build: { assetsInlineLimit: 0 } },
});
