import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "Editor de video",
  description: "Sube un video, transcribe el habla, edita subtítulos y exporta clips cortos.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="es-PE">
      <body>{children}</body>
    </html>
  );
}
