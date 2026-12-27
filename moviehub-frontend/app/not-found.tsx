import Link from "next/link";
import Logo from "@/components/Logo";

export default function NotFound() {
  return (
    <main className="flex min-h-svh flex-col items-center justify-center bg-gradient-to-b from-white to-soft px-5 py-16 text-center">
      <Link href="/homepage" aria-label="AtlasWatch home">
        <Logo className="h-12 w-10" />
      </Link>
      <h1 className="app-display enter mt-10">This page isn&apos;t showing.</h1>
      <p className="mt-5 max-w-md text-lg leading-7 text-muted">
        It may have moved, or the link might be incomplete.
      </p>
      <div className="mt-9 flex flex-wrap justify-center gap-3">
        <Link href="/homepage" className="btn-primary">
          Go home
        </Link>
        <Link href="/search" className="btn-secondary">
          Search films
        </Link>
      </div>
    </main>
  );
}
