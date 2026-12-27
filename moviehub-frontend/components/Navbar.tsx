"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useAuth } from "@/components/AuthProvider";
import Logo from "@/components/Logo";
import SearchIcon from "@/components/SearchIcon";
import { logout } from "@/lib/api";
import { MAX_SEARCH_LENGTH } from "@/lib/types";

const PUBLIC_NAV_LINKS = [
  { href: "/homepage", label: "Home" },
  { href: "/search", label: "Search" },
  { href: "/pick-for-me", label: "Pick for me" },
];

const PRIVATE_NAV_LINKS = [
  { href: "/watchlist", label: "Watchlist" },
];

export default function Navbar() {
  const [query, setQuery] = useState("");
  const [mobileOpen, setMobileOpen] = useState(false);
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const { isAuthenticated } = useAuth();
  const navLinks = isAuthenticated ? [...PUBLIC_NAV_LINKS, ...PRIVATE_NAV_LINKS] : PUBLIC_NAV_LINKS;
  // The home page has its own large search box.
  const showSearch = pathname !== "/homepage";

  useEffect(() => {
    setQuery(searchParams.get("q") ?? "");
  }, [searchParams]);

  useEffect(() => {
    setMobileOpen(false);
  }, [pathname]);

  useEffect(() => {
    if (!mobileOpen) return;
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === "Escape") setMobileOpen(false);
    };
    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [mobileOpen]);

  const handleSearch = (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = query.trim();
    if (!trimmed) return;
    router.push(`/search?q=${encodeURIComponent(trimmed)}`);
    setMobileOpen(false);
  };

  const handleLogout = async () => {
    try {
      await logout();
    } catch {
      // Even if the API fails, the safest UX is to move the user to login.
    }
    router.push("/login");
    router.refresh();
  };

  const searchForm = (
    <form onSubmit={handleSearch} role="search" className="search-pill h-12 w-full px-4">
      <SearchIcon className="h-5 w-5 shrink-0 text-muted" />
      <input
        type="text"
        value={query}
        maxLength={MAX_SEARCH_LENGTH}
        onChange={(event) => setQuery(event.target.value)}
        placeholder="Search for a film"
        aria-label="Search for a film"
        className="text-base md:text-[0.9375rem]"
      />
    </form>
  );

  return (
    <header className="app-header sticky top-0 z-50">
      <div
        className={`mx-auto flex h-20 w-full max-w-[90rem] items-center gap-6 px-5 sm:px-9 md:grid ${
          showSearch ? "md:grid-cols-[auto_minmax(0,1fr)_auto] xl:grid-cols-[1fr_minmax(0,26rem)_1fr]" : "md:grid-cols-[1fr_auto_1fr]"
        }`}
      >
        <nav aria-label="Main" className="flex min-w-0 items-center gap-6">
          <Link href="/homepage" aria-label="AtlasWatch home" className="flex shrink-0 items-center gap-2">
            <Logo className="h-9 w-8" />
            {showSearch && <span className="text-lg font-semibold tracking-[-0.032em] md:hidden">AtlasWatch</span>}
          </Link>
          <div className="hidden items-center gap-5 lg:flex">
            {navLinks.map((link) => (
              <Link
                key={link.href}
                href={link.href}
                aria-current={pathname === link.href ? "page" : undefined}
                className={`whitespace-nowrap text-[0.9375rem] font-medium transition-colors duration-200 hover:text-ink ${
                  pathname === link.href ? "text-ink" : "text-muted"
                }`}
              >
                {link.label}
              </Link>
            ))}
          </div>
        </nav>

        <div className={showSearch ? "mx-auto hidden w-full max-w-[26rem] md:block" : "flex flex-1 justify-center"}>
          {showSearch ? (
            searchForm
          ) : (
            <Link href="/homepage" className="text-xl font-semibold tracking-[-0.035em]">
              AtlasWatch
            </Link>
          )}
        </div>

        <div className={`flex items-center justify-end gap-1 ${showSearch ? "ml-auto" : ""}`}>
          <div className="hidden items-center gap-1 lg:flex">
            {isAuthenticated ? (
              <button type="button" onClick={handleLogout} className="btn-ghost">
                Log out
              </button>
            ) : (
              <>
                <Link href="/login" className="btn-ghost">
                  Log in
                </Link>
                <Link href="/register" className="btn-primary">
                  Sign up
                </Link>
              </>
            )}
          </div>

          <button
            type="button"
            onClick={() => setMobileOpen((open) => !open)}
            className="flex h-11 w-11 items-center justify-center rounded-full bg-chip transition-colors hover:bg-chip-strong lg:hidden"
            aria-label={mobileOpen ? "Close menu" : "Open menu"}
            aria-expanded={mobileOpen}
            aria-controls="mobile-menu"
          >
            <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2} aria-hidden="true">
              {mobileOpen ? (
                <path strokeLinecap="round" d="M6 18L18 6M6 6l12 12" />
              ) : (
                <path strokeLinecap="round" d="M4 9h16M4 15h16" />
              )}
            </svg>
          </button>
        </div>
      </div>

      {mobileOpen && (
        <div
          id="mobile-menu"
          className="menu-in absolute inset-x-3 top-[4.75rem] rounded-3xl bg-white p-4 shadow-[var(--shadow-float)] ring-1 ring-line sm:left-auto sm:right-9 sm:w-80 lg:hidden"
        >
          <div className="mb-3 md:hidden">{searchForm}</div>
          <nav aria-label="Menu" className="flex flex-col">
            {navLinks.map((link) => (
              <Link
                key={link.href}
                href={link.href}
                onClick={() => setMobileOpen(false)}
                aria-current={pathname === link.href ? "page" : undefined}
                className={`rounded-2xl px-3 py-2.5 text-2xl font-medium tracking-[-0.032em] ${
                  pathname === link.href ? "text-ink" : "text-muted"
                }`}
              >
                {link.label}
              </Link>
            ))}
          </nav>
          <div className="mt-4 flex gap-2">
            {isAuthenticated ? (
              <button type="button" onClick={handleLogout} className="btn-secondary flex-1">
                Log out
              </button>
            ) : (
              <>
                <Link href="/login" className="btn-secondary flex-1">
                  Log in
                </Link>
                <Link href="/register" className="btn-primary flex-1">
                  Sign up
                </Link>
              </>
            )}
          </div>
        </div>
      )}
    </header>
  );
}
