import { Suspense } from "react";
import { cookies } from "next/headers";
import { AuthProvider } from "@/components/AuthProvider";
import Navbar from "@/components/Navbar";

export default async function AppLayout({ children }: { children: React.ReactNode }) {
  const cookieStore = await cookies();
  // The jwt cookie lasts 30 minutes. A remaining refresh token still means signed
  // in: the first API call gets a 401 and lib/api.ts renews the session. This only
  // decides what to show; the backend checks every request.
  const isAuthenticated = Boolean(
    cookieStore.get("jwt")?.value || cookieStore.get("refreshToken")?.value
  );

  return (
    <AuthProvider isAuthenticated={isAuthenticated}>
      <div className="min-h-screen text-white">
        <Suspense fallback={null}>
          <Navbar />
        </Suspense>
        <main className="pb-16">{children}</main>
        <footer className="px-6 pb-8 text-center text-xs text-white/50">
          Film data and images come from{" "}
          <a className="underline hover:text-white" href="https://www.themoviedb.org" rel="noreferrer" target="_blank">
            TMDB
          </a>
          . This product uses the TMDB API but is not endorsed or certified by TMDB.
        </footer>
      </div>
    </AuthProvider>
  );
}
