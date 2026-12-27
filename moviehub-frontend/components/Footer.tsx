"use client";

import Link from "next/link";
import { useAuth } from "@/components/AuthProvider";

export default function Footer() {
  const { isAuthenticated } = useAuth();

  return (
    <footer className="on-soft mt-16 bg-soft">
      <div className="mx-auto max-w-[90rem] px-5 pb-10 pt-20 sm:px-9 sm:pt-28">
        <div className="grid gap-14 lg:grid-cols-[1.4fr_1fr]">
          <div>
            <p className="app-display max-w-xl">Less scrolling. More watching.</p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link href="/pick-for-me" className="btn-primary">
                Pick for me
              </Link>
              <Link href={isAuthenticated ? "/watchlist" : "/register"} className="btn-secondary">
                {isAuthenticated ? "Your watchlist" : "Sign up"}
              </Link>
            </div>
          </div>

          <nav aria-label="Footer" className="grid grid-cols-2 gap-8 self-end text-lg font-medium tracking-[-0.022em]">
            <div className="flex flex-col items-start gap-3">
              <p className="font-normal text-muted">Films</p>
              <Link href="/homepage">Home</Link>
              <Link href="/search">Search</Link>
              <Link href="/pick-for-me">Pick for me</Link>
            </div>
            <div className="flex flex-col items-start gap-3">
              <p className="font-normal text-muted">Account</p>
              {isAuthenticated ? (
                <Link href="/watchlist">Watchlist</Link>
              ) : (
                <>
                  <Link href="/login">Log in</Link>
                  <Link href="/register">Sign up</Link>
                </>
              )}
            </div>
          </nav>
        </div>

        <p className="mt-20 text-sm leading-6 text-muted">
          Film data and images come from{" "}
          <a className="tap-link underline underline-offset-2 hover:text-ink" href="https://www.themoviedb.org" rel="noreferrer" target="_blank">
            TMDB
          </a>
          . This product uses the TMDB API but is not endorsed or certified by TMDB.
        </p>
      </div>
    </footer>
  );
}
