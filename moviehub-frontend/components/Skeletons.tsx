"use client";

function Block({ className }: { className: string }) {
  return <div className={`skeleton-block ${className}`} />;
}

export function HomePageSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading films">
      <div className="flex min-h-[78svh] flex-col items-center justify-center gap-5 px-5">
        <Block className="h-14 w-64 sm:h-20 sm:w-[28rem]" />
        <Block className="h-14 w-80 max-w-full sm:h-20 sm:w-[40rem]" />
        <Block className="mt-4 h-20 w-full max-w-2xl !rounded-full" />
      </div>
      <div className="app-page space-y-8">
        <Block className="h-11 w-72" />
        <GridSkeleton count={12} />
      </div>
    </div>
  );
}

export function SearchSkeleton() {
  return (
    <div className="app-page space-y-10 pt-10" aria-busy="true" aria-label="Loading search results">
      <div className="space-y-3">
        <Block className="h-11 w-72 max-w-full" />
        <Block className="h-4 w-36" />
      </div>
      <GridSkeleton count={12} />
    </div>
  );
}

export function MovieDetailsSkeleton() {
  return (
    <div className="app-page" aria-busy="true" aria-label="Loading film">
      <Block className="mb-6 h-6 w-16" />
      <div className="grid gap-10 lg:grid-cols-[minmax(0,26rem)_minmax(0,1fr)] lg:gap-16">
        <Block className="mx-auto aspect-[2/3] w-full max-w-[26rem] !rounded-3xl" />
        <div className="space-y-5 lg:pt-10">
          <Block className="h-16 w-4/5" />
          <Block className="h-5 w-56" />
          <Block className="h-4 w-full max-w-2xl" />
          <Block className="h-4 w-11/12 max-w-2xl" />
          <Block className="h-4 w-3/5 max-w-2xl" />
          <div className="flex gap-3 pt-3">
            <Block className="h-12 w-40 !rounded-full" />
            <Block className="h-12 w-40 !rounded-full" />
          </div>
        </div>
      </div>
    </div>
  );
}

export function WatchlistSkeleton() {
  return (
    <div className="app-page space-y-10 pt-10" aria-busy="true" aria-label="Loading watchlist">
      <div className="space-y-5">
        <Block className="h-12 w-72 max-w-full" />
        <Block className="h-10 w-80 max-w-full !rounded-full" />
      </div>
      <GridSkeleton count={6} />
    </div>
  );
}

export function GridSkeleton({ count = 6 }: { count?: number }) {
  return (
    <div className="poster-grid">
      {Array.from({ length: count }, (_, index) => (
        <div key={index}>
          <Block className="aspect-[2/3] w-full" />
          <Block className="mt-3 h-4 w-5/6" />
          <Block className="mt-2 h-3 w-20" />
        </div>
      ))}
    </div>
  );
}
