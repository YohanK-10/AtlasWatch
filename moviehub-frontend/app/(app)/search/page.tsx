"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { useAuth } from "@/components/AuthProvider";
import MovieCard from "@/components/MovieCard";
import Reveal from "@/components/Reveal";
import SearchIcon from "@/components/SearchIcon";
import StatusPanel from "@/components/StatusPanel";
import { SearchSkeleton } from "@/components/Skeletons";
import { ApiError, searchMovies } from "@/lib/api";
import { MAX_SEARCH_LENGTH, type TmdbMovie } from "@/lib/types";

export default function SearchPage() {
  return (
    <Suspense fallback={<SearchSkeleton />}>
      <SearchContent />
    </Suspense>
  );
}

function getSearchErrorCopy(error: unknown, query: string) {
  if (error instanceof ApiError && error.status === 400 && query.length > MAX_SEARCH_LENGTH) {
    return {
      title: "That search is too long",
      description: `Use ${MAX_SEARCH_LENGTH} characters or fewer. Part of the title is enough.`,
    };
  }

  if (error instanceof ApiError && error.kind === "network") {
    return {
      title: "Search can't reach the backend",
      description:
        "AtlasWatch could not connect to the API, so search results never came back. Start the backend and try the query again.",
    };
  }

  if (error instanceof ApiError && error.status && error.status >= 500) {
    return {
      title: "Search is temporarily unavailable",
      description:
        "Our film data source isn't responding, and none of the films we already know match. Give it another try in a moment.",
    };
  }

  return {
    title: "We couldn't load search results",
    description:
      "The request did not complete successfully. Try again or adjust the query.",
  };
}

function SearchContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { isAuthenticated } = useAuth();
  const query = (searchParams.get("q") ?? "").trim();

  const [results, setResults] = useState<TmdbMovie[]>([]);
  const [page, setPage] = useState(1);
  const [totalPages, setTotalPages] = useState(1);
  const [totalResults, setTotalResults] = useState(0);
  const [fromSavedFilms, setFromSavedFilms] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [retryToken, setRetryToken] = useState(0);
  const [input, setInput] = useState("");

  useEffect(() => {
    setPage(1);
  }, [query]);

  useEffect(() => {
    if (!query) {
      setResults([]);
      setTotalPages(1);
      setTotalResults(0);
      setError(null);
      setLoading(false);
      return;
    }

    let active = true;
    setLoading(true);
    setError(null);

    void searchMovies(query, page)
      .then((data) => {
        if (!active) return;
        setResults(data.results ?? []);
        setFromSavedFilms(data.fromSavedFilms ?? false);
        setTotalPages(Math.max(1, data.total_pages ?? 1));
        setTotalResults(data.total_results ?? data.results?.length ?? 0);
      })
      .catch((loadError) => {
        if (!active) return;
        setResults([]);
        setTotalPages(1);
        setTotalResults(0);
        setError(loadError);
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, [page, query, retryToken]);

  if (!query) {
    return (
      <div className="app-page flex min-h-[68svh] flex-col items-center justify-center text-center">
        <h1 className="app-display enter">What&apos;s it called?</h1>
        <form
          role="search"
          onSubmit={(event) => {
            event.preventDefault();
            const trimmed = input.trim();
            if (trimmed) router.push(`/search?q=${encodeURIComponent(trimmed)}`);
          }}
          className="enter mt-9 w-full max-w-2xl rounded-full bg-chip p-2 ring-1 ring-line"
          style={{ "--delay": "90ms" } as React.CSSProperties}
        >
          <label className="search-pill h-16 px-5">
            <SearchIcon className="h-6 w-6 shrink-0 text-muted" />
            <input
              type="text"
              value={input}
              maxLength={MAX_SEARCH_LENGTH}
              onChange={(event) => setInput(event.target.value)}
              placeholder="A title, or part of one"
              aria-label="Search for a film"
              className="text-lg"
            />
          </label>
        </form>
        <div className="mt-8 flex flex-wrap justify-center gap-3">
          <button type="button" onClick={() => router.push("/pick-for-me")} className="btn-primary">
            Pick a film for me
          </button>
          <button
            type="button"
            onClick={() => router.push(isAuthenticated ? "/watchlist" : "/homepage")}
            className="btn-secondary"
          >
            {isAuthenticated ? "Open watchlist" : "See what's trending"}
          </button>
        </div>
      </div>
    );
  }

  if (loading) {
    return <SearchSkeleton />;
  }

  return (
    <div className="app-page !pt-10">
      <div className="enter mb-10">
        <h1 className="app-section-title break-words">{query}</h1>
        <p className="mt-3 text-muted">
          {fromSavedFilms
            ? "Full search isn't available right now. These are matches among the films we already know."
            : `${totalResults.toLocaleString("en-US")} result${totalResults === 1 ? "" : "s"}`}
        </p>
      </div>

      {error ? (
        <StatusPanel
          {...getSearchErrorCopy(error, query)}
          tone="error"
          actionLabel="Retry search"
          onAction={() => setRetryToken((current) => current + 1)}
          secondaryLabel="Browse homepage"
          onSecondaryAction={() => router.push("/homepage")}
        />
      ) : results.length === 0 ? (
        <StatusPanel
          title="No films found"
          description={`Nothing matches "${query}". Try fewer words or a different spelling.`}
          actionLabel="Search again"
          onAction={() => router.push("/search")}
          secondaryLabel="Pick a film for me"
          onSecondaryAction={() => router.push("/pick-for-me")}
        />
      ) : (
        <>
          <div className="poster-grid">
            {results.map((movie, index) => (
              <Reveal key={movie.id} delay={(index % 6) * 45}>
                <MovieCard
                  tmdbId={movie.id}
                  title={movie.title}
                  posterPath={movie.poster_path}
                  rating={movie.vote_average}
                  releaseDate={movie.release_date}
                />
              </Reveal>
            ))}
          </div>

          {totalPages > 1 && (
            <nav aria-label="Result pages" className="mt-16 flex items-center justify-center gap-4">
              <button
                type="button"
                onClick={() => setPage((current) => Math.max(1, current - 1))}
                disabled={page === 1}
                className="btn-secondary"
              >
                Previous
              </button>
              <span className="text-[0.9375rem] text-muted">
                {page} of {totalPages}
              </span>
              <button
                type="button"
                onClick={() => setPage((current) => Math.min(totalPages, current + 1))}
                disabled={page === totalPages}
                className="btn-secondary"
              >
                Next
              </button>
            </nav>
          )}
        </>
      )}
    </div>
  );
}
