/* eslint-disable @next/next/no-img-element */

import Link from "next/link";
import Logo from "@/components/Logo";

const POSTERS = [
  "/posters/interstellar.jpg",
  "/posters/Dune.jpeg",
  "/posters/oppenheimer.jpg",
  "/posters/worst.jpg",
];

/** The shared frame of the account pages: a form on the left, slowly moving posters on the right. */
export default function AuthShell({
  title,
  subtitle,
  children,
}: {
  title: string;
  subtitle: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <div className="grid min-h-svh md:grid-cols-2">
      <div className="flex flex-col px-5 sm:px-9">
        <header className="flex h-20 items-center">
          <Link href="/homepage" aria-label="AtlasWatch home" className="flex items-center gap-2">
            <Logo className="h-9 w-8" />
            <span className="text-lg font-semibold tracking-[-0.032em]">AtlasWatch</span>
          </Link>
        </header>
        <main className="enter mx-auto flex w-full max-w-[25.5rem] flex-1 flex-col justify-center pb-24 pt-6">
          <h1 className="text-center text-[1.75rem] font-medium leading-tight tracking-[-0.032em]">{title}</h1>
          <p className="mt-2 text-center leading-6 text-muted">{subtitle}</p>
          <div className="mt-8">{children}</div>
        </main>
      </div>

      <div aria-hidden="true" className="relative hidden overflow-hidden bg-chip md:block">
        <div className="sticky top-0 h-svh overflow-hidden">
          <div className="poster-column flex flex-col items-center">
            {[...POSTERS, ...POSTERS].map((src, index) => (
              <img
                key={index}
                src={src}
                alt=""
                className={`mb-6 aspect-[2/3] rounded-2xl object-cover ${index % 2 === 0 ? "w-[54%]" : "w-[36%]"}`}
              />
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
