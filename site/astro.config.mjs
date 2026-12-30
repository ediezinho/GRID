import { defineConfig } from "astro/config";
import sitemap from "@astrojs/sitemap";

// O endereço vem da publicação (SITE_URL). Quando houver um domínio próprio, é só trocar lá.
export default defineConfig({
  site: process.env.SITE_URL || "http://localhost:4321",
  trailingSlash: "never",
  build: { format: "file", inlineStylesheets: "never" },
  integrations: [sitemap({ filter: (p) => !p.endsWith("/404") })],
  devToolbar: { enabled: false },
});
