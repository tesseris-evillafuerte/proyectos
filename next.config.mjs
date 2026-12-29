/** @type {import('next').NextConfig} */
const nextConfig = {
  serverExternalPackages: ["@electric-sql/pglite", "ffmpeg-static", "ffprobe-static", "pg"],
  outputFileTracingIncludes: {
    "/api/**": [
      "./node_modules/ffmpeg-static/ffmpeg",
      "./node_modules/ffprobe-static/**",
      "./scripts/transcribe_local.py",
      "./public/fonts/**",
    ],
  },
};

export default nextConfig;
