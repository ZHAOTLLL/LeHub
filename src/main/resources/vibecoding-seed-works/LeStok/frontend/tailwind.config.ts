import type { Config } from "tailwindcss";

const config: Config = {
  content: ["./index.html", "./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      colors: {
        brand: {
          DEFAULT: "#0f172a",
          accent: "#1d4ed8",
          soft: "#eff6ff",
        },
      },
    },
  },
  plugins: [],
};

export default config;
