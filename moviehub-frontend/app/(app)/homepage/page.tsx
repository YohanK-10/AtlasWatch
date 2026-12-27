"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import MovieCard from "@/components/MovieCard";
import RemoteImage from "@/components/RemoteImage";
import Reveal from "@/components/Reveal";
import SearchIcon from "@/components/SearchIcon";
import StatusPanel from "@/components/StatusPanel";
import { HomePageSkeleton } from "@/components/Skeletons";
import { ApiError, getTrending } from "@/lib/api";
import {
  BACKDROP_PLACEHOLDER,
  MAX_SEARCH_LENGTH,
  POSTER_PLACEHOLDER,
  backdropUrl,
  posterUrl,
  type TmdbMovie,
} from "@/lib/types";

function getHomepageErrorCopy(error: unknown) {
  if (error instanceof ApiError && error.kind === "network") {
    return {
      title: "AtlasWatch can't reach the API right now",
      description:
        "Trending movies are loaded from the backend service, and that service looks unreachable at the moment. Make sure the backend is running and try again.",
    };
  }

  if (error instanceof ApiError && error.status && error.status >= 500) {
    return {
      title: "Trending movies are temporarily unavailable",
      description:
        "Something behind the trending feed isn't responding. Try again in a moment.",
    };
  }

  return {
    title: "We couldn't load the homepage",
    description:
      "Something went wrong while loading the trending feed. Refresh the page or try again.",
  };
}

/** Long titles get smaller type, so every film fits the same space. */
function heroTitleSize(title: string) {
  if (title.length > 34) return "text-3xl sm:text-4xl lg:text-5xl";
  if (title.length > 18) return "text-4xl sm:text-5xl lg:text-6xl";
  return "text-[clamp(2.6rem,6.2vw,5rem)]";
}

export default function HomePage() {
  const [trending, setTrending] = useState<TmdbMovie[]>([]);
  const [fromSavedFilms, setFromSavedFilms] = useState(false);
  const [heroIdx, setHeroIdx] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [heroPaused, setHeroPaused] = useState(false);
  const [query, setQuery] = useState("");
  const router = useRouter();

  const loadTrending = async () => {
    setLoading(true);
    setError(null);

    try {
      const data = await getTrending();
      setTrending(data.results ?? []);
      setFromSavedFilms(data.fromSavedFilms ?? false);
      setHeroIdx(0);
    } catch (loadError) {
      setTrending([]);
      setError(loadError);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadTrending();
  }, []);

  const heroMovies = trending.slice(0, 5);

  useEffect(() => {
    if (heroMovies.length === 0 || heroPaused) return;
    // Text that keeps changing is hard to read for people who ask for less motion.
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

    const id = window.setInterval(() => {
      setHeroIdx((current) => (current + 1) % heroMovies.length);
    }, 4500);

    return () => window.clearInterval(id);
  }, [heroMovies.length, heroPaused]);

  const hero = heroMovies[heroIdx];

  const handleSearch = (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = query.trim();
    if (trimmed) router.push(`/search?q=${encodeURIComponent(trimmed)}`);
  };

  if (loading) {
    return <HomePageSkeleton />;
  }

  if (error) {
    const copy = getHomepageErrorCopy(error);
    return (
      <div className="app-page">
        <StatusPanel
          title={copy.title}
          description={copy.description}
          tone="error"
          actionLabel="Retry"
          onAction={() => void loadTrending()}
          secondaryLabel="Go to search"
          onSecondaryAction={() => router.push("/search")}
        />
      </div>
    );
  }

  if (trending.length === 0) {
    return (
      <div className="app-page">
        <StatusPanel
          title="No trending movies yet"
          description="The trending feed came back empty. Try again, or use search to find a title directly."
          actionLabel="Try again"
          onAction={() => void loadTrending()}
          secondaryLabel="Search movies"
          onSecondaryAction={() => router.push("/search")}
        />
      </div>
    );
  }

  return (
    <>
      {hero && (
        <section
          aria-label={fromSavedFilms ? "Popular films" : "Trending films"}
          className="enter -mt-20 flex min-h-[92svh] flex-col items-center justify-center bg-gradient-to-b from-white to-soft px-5 pb-16 pt-28 text-center"
        >
          <div
            className="w-full"
            onMouseEnter={() => setHeroPaused(true)}
            onMouseLeave={() => setHeroPaused(false)}
            onFocus={() => setHeroPaused(true)}
            onBlur={() => setHeroPaused(false)}
          >
            <h1 className="app-display">Tonight, how about</h1>
            <div className="mx-auto mt-1 flex h-48 max-w-6xl items-start justify-center sm:h-24 lg:h-28">
              <Link
                key={hero.id}
                href={`/movie/${hero.id}`}
                prefetch={false}
                className="phrase group inline-flex max-w-full flex-col items-center gap-x-5 gap-y-3 rounded-2xl sm:h-full sm:flex-row"
              >
                <span
                  className={`line-clamp-2 min-w-0 pb-[0.14em] font-bold leading-[1.02] tracking-[-0.035em] ${heroTitleSize(hero.title)}`}
                >
                  {hero.title}
                </span>
                <span className="media block h-14 w-24 shrink-0 -rotate-3 rounded-xl transition-transform duration-500 group-hover:rotate-0 sm:h-20 sm:w-32 sm:rounded-2xl">
                  <RemoteImage
                    src={backdropUrl(hero.backdrop_path, "w780")}
                    fallbackSrc={BACKDROP_PLACEHOLDER}
                    alt=""
                    className="h-full w-full object-cover"
                  />
                </span>
              </Link>
            </div>
          </div>

          <form
            onSubmit={handleSearch}
            role="search"
            className="mt-6 flex w-full max-w-2xl items-center gap-2 rounded-full bg-chip p-2 ring-1 ring-line"
          >
            <label className="search-pill h-14 min-w-0 flex-1 px-5 sm:h-16">
              <SearchIcon className="h-6 w-6 shrink-0 text-muted" />
              <input
                type="text"
                value={query}
                maxLength={MAX_SEARCH_LENGTH}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Search for a film"
                aria-label="Search for a film"
                className="text-lg"
              />
            </label>
            <button
              type="submit"
              aria-label="Search"
              className="flex h-14 w-14 shrink-0 items-center justify-center rounded-full bg-white ring-1 ring-line transition-colors duration-200 hover:bg-ink hover:text-white sm:h-16 sm:w-16"
            >
              <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2} aria-hidden="true">
                <path strokeLinecap="round" strokeLinejoin="round" d="M5 12h14m-6-6l6 6-6 6" />
              </svg>
            </button>
          </form>

          <Link href="/pick-for-me" className="btn-primary mt-10 !min-h-14 !px-7 !text-base">
            Pick a film for me
          </Link>
        </section>
      )}

      <section className="app-page !pb-10 !pt-20">
        <Reveal className="mb-9">
          <h2 className="app-section-title">In the spotlight</h2>
        </Reveal>
        <div className="no-scrollbar -mx-5 flex snap-x scroll-px-5 gap-5 overflow-x-auto px-5 pb-2 sm:-mx-9 sm:scroll-px-9 sm:gap-6 sm:px-9">
          {heroMovies.map((movie, index) => (
            <Reveal key={movie.id} delay={index * 70} className="w-[82vw] shrink-0 snap-start sm:w-[25rem]">
              <Link href={`/movie/${movie.id}`} prefetch={false} className="group block rounded-3xl">
                <div className="media aspect-[4/3] rounded-3xl">
                  <RemoteImage
                    src={backdropUrl(movie.backdrop_path, "w780")}
                    fallbackSrc={BACKDROP_PLACEHOLDER}
                    alt=""
                    className="zoom-img h-full w-full object-cover"
                    loading="lazy"
                  />
                </div>
                <h3 className="mt-5 text-[1.6rem] font-medium leading-[1.12] tracking-[-0.032em]">{movie.title}</h3>
                <p className="mt-2 line-clamp-3 leading-[1.4] text-muted">
                  {movie.overview || "Open the film for its details and reviews."}
                </p>
              </Link>
            </Reveal>
          ))}
        </div>
      </section>

      <section className="app-page !py-10">
        <Reveal className="app-card on-soft grid items-center gap-10 overflow-hidden px-6 pt-12 sm:px-12 md:grid-cols-2 md:pt-0">
          <div className="md:py-20">
            <h2 className="app-section-title">Can&apos;t agree on a film?</h2>
            <p className="mt-4 max-w-md text-lg leading-7 text-muted">
              Choose a mood, how long you have and an era. AtlasWatch gives you a short list and says why each film is on it.
            </p>
            <Link href="/pick-for-me" className="btn-primary mt-8">
              Get a short list
            </Link>
          </div>
          <div aria-hidden="true" className="flex h-64 items-start justify-center gap-4 md:h-[26rem] md:pt-14">
            {trending.slice(5, 8).map((movie, index) => (
              <div
                key={movie.id}
                className={`media aspect-[2/3] w-1/3 max-w-52 shrink-0 rounded-2xl shadow-[var(--shadow-float)] ${index === 1 ? "mt-0" : "mt-12"}`}
              >
                <RemoteImage
                  src={posterUrl(movie.poster_path, "w342")}
                  fallbackSrc={POSTER_PLACEHOLDER}
                  alt=""
                  className="h-full w-full object-cover"
                  loading="lazy"
                />
              </div>
            ))}
          </div>
        </Reveal>
      </section>

      <section className="app-page !pt-12">
        <Reveal className="mb-9 flex flex-col gap-5 sm:flex-row sm:items-end sm:justify-between">
          <div>
            <h2 className="app-section-title">{fromSavedFilms ? "Popular films" : "Trending today"}</h2>
            {fromSavedFilms && (
              <p className="mt-3 max-w-2xl text-muted">
                Today&apos;s trending list isn&apos;t available right now, so these are popular films we already know.
              </p>
            )}
          </div>
          <button type="button" onClick={() => void loadTrending()} className="btn-secondary w-fit">
            Refresh
          </button>
        </Reveal>

        <div className="poster-grid">
          {trending.map((movie, index) => (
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
      </section>
    </>
  );
}
