import type { Metadata } from "next";
import { Inter_Tight } from "next/font/google";
import "./globals.css";

// Downloaded once while building and served from our own site, so visitors'
// browsers never contact Google.
const appFont = Inter_Tight({
  subsets: ["latin", "latin-ext"],
  variable: "--font-app",
  display: "swap",
});

export const metadata: Metadata = {
  title: "AtlasWatch — Movie Discovery & Recommendations",
  description: "Discover trending movies, build your watchlist, and share reviews.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="en" className={appFont.variable}>
      <body className="antialiased">
        {children}
      </body>
    </html>
  );
}
