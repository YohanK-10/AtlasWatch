"use client";

import { useCallback, useDeferredValue, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useAuth } from "@/components/AuthProvider";
import FeedbackBanner from "@/components/FeedbackBanner";
import RemoteImage from "@/components/RemoteImage";
import Reveal from "@/components/Reveal";
import StatusPanel from "@/components/StatusPanel";
import {
  ApiError,
  getColdStartRecommendations,
  getErrorMessage,
  getRecommendations,
} from "@/lib/api";
import {
  POSTER_PLACEHOLDER,
  posterUrl,
  type RecommendationMood,
  type RecommendationReleaseEra,
  type RecommendationResponse,
  type RecommendationRuntimePreference,
} from "@/lib/types";

const STARTER_GENRE_OPTIONS = [
  "action",
  "adventure",
  "animation",
  "comedy",
  "crime",
  "drama",
  "fantasy",
  "horror",
  "mystery",
  "romance",
  "science fiction",
  "thriller",
] as const;

const STARTER_KEYWORD_OPTIONS = [
  "coming of age",
  "courtroom",
  "found family",
  "heist",
  "mind game",
  "mystery box",
  "psychological",
  "revenge",
  "road trip",
  "slow burn",
  "space",
  "survival",
  "time travel",
] as const;

const MAX_SELECTED_MOODS = 5;

const MOOD_OPTIONS: { value: RecommendationMood; label: string; description: string }[] = [
  { value: "any", label: "Open to anything", description: "No mood bias, just strong all-around picks." },
  { value: "comforting", label: "Comforting", description: "Warm, easy, low-friction choices." },
  { value: "cozy", label: "Cozy", description: "Soft, familiar, low-stakes comfort." },
  { value: "funny", label: "Funny", description: "Lighter picks with playful energy." },
  { value: "tense", label: "Tense", description: "Suspense, momentum, and edge-of-seat energy." },
  { value: "dark", label: "Dark", description: "Heavier, sharper, moodier stories." },
  { value: "emotional", label: "Emotional", description: "Character-driven and feeling-forward." },
  { value: "thoughtful", label: "Thoughtful", description: "Ideas, reflection, and slower payoff." },
  { value: "adventurous", label: "Adventurous", description: "Escapist, bigger-scale, and propulsive." },
  { value: "romantic", label: "Romantic", description: "Connection, chemistry, and yearning." },
  { value: "hopeful", label: "Hopeful", description: "A more uplifting or restorative finish." },
  { value: "bittersweet", label: "Bittersweet", description: "Tender, wistful, and mixed-emotion stories." },
  { value: "mind-bending", label: "Mind-bending", description: "Twisty ideas and reality-shifting plots." },
  { value: "eerie", label: "Eerie", description: "Unsettling atmosphere without full chaos." },
  { value: "inspiring", label: "Inspiring", description: "A lift, a push, or a sense of momentum." },
];

const RUNTIME_OPTIONS: { value: RecommendationRuntimePreference; label: string; description: string }[] = [
  { value: "any", label: "Any length", description: "Runtime is not part of the decision." },
  { value: "short", label: "Short", description: "Best when you want a lower-commitment watch." },
  { value: "medium", label: "Medium", description: "A balanced pick for a standard movie session." },
  { value: "long", label: "Long", description: "For when you want a bigger, more immersive watch." },
];

const RELEASE_ERA_OPTIONS: { value: RecommendationReleaseEra; label: string }[] = [
  { value: "any", label: "Any era" },
  { value: "pre-1980", label: "Before 1980" },
  { value: "1980s", label: "1980s" },
  { value: "1990s", label: "1990s" },
  { value: "2000s", label: "2000s" },
  { value: "2010s", label: "2010s" },
  { value: "2020s", label: "2020s" },
];

const PICK_FOR_ME_SESSION_KEY = "atlaswatch:pick-for-me:v1";

interface PersistedPickForMeState {
  authenticated: boolean;
  selectedMoods: RecommendationMood[];
  runtimePreference: RecommendationRuntimePreference;
  selectedReleaseEras: RecommendationReleaseEra[];
  limit: number;
  starterGenres: string[];
  starterKeywords: string[];
  seedMovieInput: string;
  results: RecommendationResponse[];
  refreshToken?: string;
  seenTmdbIds: number[];
}

function readPersistedState(authenticated: boolean): PersistedPickForMeState | null {
  try {
    const raw = window.sessionStorage.getItem(PICK_FOR_ME_SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedPickForMeState>;
    if (
      parsed.authenticated !== authenticated ||
      !Array.isArray(parsed.selectedMoods) ||
      !Array.isArray(parsed.selectedReleaseEras) ||
      !Array.isArray(parsed.results) ||
      typeof parsed.runtimePreference !== "string" ||
      typeof parsed.limit !== "number"
    ) {
      return null;
    }
    return {
      authenticated,
      selectedMoods: parsed.selectedMoods,
      runtimePreference: parsed.runtimePreference as RecommendationRuntimePreference,
      selectedReleaseEras: parsed.selectedReleaseEras,
      limit: parsed.limit,
      starterGenres: Array.isArray(parsed.starterGenres) ? parsed.starterGenres : [],
      starterKeywords: Array.isArray(parsed.starterKeywords) ? parsed.starterKeywords : [],
      seedMovieInput: typeof parsed.seedMovieInput === "string" ? parsed.seedMovieInput : "",
      results: parsed.results,
      refreshToken: parsed.refreshToken,
      seenTmdbIds: Array.isArray(parsed.seenTmdbIds)
        ? parsed.seenTmdbIds.filter((id): id is number => Number.isInteger(id) && id > 0).slice(-50)
        : parsed.results.map((result) => result.tmdbId).slice(-50),
    };
  } catch {
    return null;
  }
}

function persistState(state: PersistedPickForMeState) {
  try {
    window.sessionStorage.setItem(PICK_FOR_ME_SESSION_KEY, JSON.stringify(state));
  } catch {
    // Recommendation persistence is a navigation convenience, not a request prerequisite.
  }
}

function createRefreshToken() {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }

  return `refresh-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function parseSeedTmdbIds(value: string) {
  const ids = value.match(/\d+/g) ?? [];

  return Array.from(
    new Set(
      ids
        .map((id) => Number(id))
        .filter((id) => Number.isInteger(id) && id > 0)
    )
  ).slice(0, 5);
}

function formatStarterLabel(value: string) {
  return value
    .split(" ")
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}

function getRecommendationErrorCopy(error: unknown) {
  if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
    return {
      title: "Sign in again to personalize your picks",
      description:
        "AtlasWatch could not read your account session, so it could not fold in your ratings, reviews, and watchlist state.",
      actionLabel: "Go to login",
      action: "/login",
    };
  }

  if (error instanceof ApiError && error.kind === "network") {
    return {
      title: "We couldn't reach the recommendation service",
      description:
        "AtlasWatch could not connect to the backend just now, so the recommendation pass never finished. Try again in a moment.",
      actionLabel: "Try again",
      action: "retry",
    };
  }

  return {
    title: "We couldn't generate recommendations right now",
    description:
      "The recommendation request did not complete successfully. Adjust the filters or retry the request.",
    actionLabel: "Try again",
    action: "retry",
  };
}

function formatRuntime(runtime: number | null) {
  if (!runtime) return null;
  const hours = Math.floor(runtime / 60);
  const mins = runtime % 60;
  return hours > 0 ? `${hours}h ${mins}m` : `${mins}m`;
}

function pickFacts(pick: RecommendationResponse) {
  return [
    pick.releaseDate?.split("-")[0],
    formatRuntime(pick.runtime) ?? "Unknown runtime",
    pick.rating && pick.rating > 0 ? `${pick.rating.toFixed(1)} / 10` : null,
    pick.genres.slice(0, 3).join(", "),
  ]
    .filter(Boolean)
    .join(" · ");
}

function Reasons({ reasons }: { reasons: string[] }) {
  if (reasons.length === 0) return null;

  return (
    <ul aria-label="Why this film" className="mt-4 space-y-1.5 text-[0.9375rem] leading-[1.45]">
      {reasons.map((reason) => (
        <li key={reason} className="flex gap-2.5">
          <span aria-hidden="true" className="mt-[0.55em] h-1.5 w-1.5 shrink-0 rounded-full bg-ink" />
          <span>{reason}</span>
        </li>
      ))}
    </ul>
  );
}

export default function PickForMePage() {
  const router = useRouter();
  const { isAuthenticated } = useAuth();
  const [selectedMoods, setSelectedMoods] = useState<RecommendationMood[]>(["any"]);
  const [runtimePreference, setRuntimePreference] = useState<RecommendationRuntimePreference>("any");
  const [selectedReleaseEras, setSelectedReleaseEras] = useState<RecommendationReleaseEra[]>(["any"]);
  const [limit, setLimit] = useState(5);
  const [starterGenres, setStarterGenres] = useState<string[]>([]);
  const [starterKeywords, setStarterKeywords] = useState<string[]>([]);
  const [seedMovieInput, setSeedMovieInput] = useState("");
  const [results, setResults] = useState<RecommendationResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [lastRefreshToken, setLastRefreshToken] = useState<string | undefined>(undefined);
  const [feedback, setFeedback] = useState<{ tone: "success" | "error" | "info"; title: string; message: string } | null>(null);
  const [sessionStateReady, setSessionStateReady] = useState(false);
  const skipRestoredAutoLoad = useRef(false);
  const sessionSeenTmdbIds = useRef<number[]>([]);
  const latestRequestId = useRef(0);
  // One token per visit, so a new visit starts with a different list.
  const visitToken = useRef<string | undefined>(undefined);
  const deferredSeedMovieInput = useDeferredValue(seedMovieInput);
  const seedTmdbIds = useMemo(() => parseSeedTmdbIds(deferredSeedMovieInput), [deferredSeedMovieInput]);

  useEffect(() => {
    // Answers still in flight belong to the previous sign-in state.
    latestRequestId.current += 1;
    const persisted = readPersistedState(isAuthenticated);
    if (persisted) {
      setSelectedMoods(persisted.selectedMoods);
      setRuntimePreference(persisted.runtimePreference);
      setSelectedReleaseEras(persisted.selectedReleaseEras);
      setLimit(persisted.limit);
      setStarterGenres(persisted.starterGenres);
      setStarterKeywords(persisted.starterKeywords);
      setSeedMovieInput(persisted.seedMovieInput);
      setResults(persisted.results);
      setLastRefreshToken(persisted.refreshToken);
      sessionSeenTmdbIds.current = persisted.seenTmdbIds;
      setLoading(false);
      skipRestoredAutoLoad.current = true;
    } else {
      sessionSeenTmdbIds.current = [];
    }
    setSessionStateReady(true);
  }, [isAuthenticated]);

  const activeMoods = useMemo(
    () => MOOD_OPTIONS.filter((option) => selectedMoods.includes(option.value)),
    [selectedMoods]
  );
  const activeRuntime = useMemo(
    () => RUNTIME_OPTIONS.find((option) => option.value === runtimePreference) ?? RUNTIME_OPTIONS[0],
    [runtimePreference]
  );
  const activeReleaseEras = useMemo(
    () => RELEASE_ERA_OPTIONS.filter((option) => selectedReleaseEras.includes(option.value)),
    [selectedReleaseEras]
  );
  const selectionSummary = useMemo(() => {
    const moodSummary =
      activeMoods.length === 1
        ? activeMoods[0]?.label ?? "Open to anything"
        : activeMoods.map((option) => option.label).join(", ");
    const runtimeSummary =
      activeRuntime.value === "any"
        ? "any runtime"
        : `${activeRuntime.label.toLowerCase()} runtime`;
    const eraSummary =
      activeReleaseEras.length === 1 && activeReleaseEras[0]?.value === "any"
        ? "any era"
        : activeReleaseEras.map((option) => option.label).join(" or ");

    return `${moodSummary} with ${runtimeSummary}, from ${eraSummary}`;
  }, [activeMoods, activeReleaseEras, activeRuntime]);

  const resultSummary = useMemo(() => {
    if (loading) {
      return `Looking for films for ${selectionSummary}.`;
    }

    if (error) {
      return "We couldn't load a shortlist.";
    }

    if (results.length === 0) {
      return `AtlasWatch found no films that fit ${selectionSummary}.`;
    }

    if (results.length === limit) {
      return `AtlasWatch found the full ${limit}-pick shortlist for ${selectionSummary}.`;
    }

    return `AtlasWatch found only ${results.length} film${results.length === 1 ? " that fits" : "s that fit"} ${selectionSummary}. We'd rather show fewer than add films that don't match. For more, try another length or decade.`;
  }, [error, limit, loading, results.length, selectionSummary]);

  const loadRecommendations = useCallback(
    async (options?: {
      moods?: RecommendationMood[];
      runtimePreference?: RecommendationRuntimePreference;
      releaseEras?: RecommendationReleaseEra[];
      limit?: number;
      starterGenres?: string[];
      starterKeywords?: string[];
      seedTmdbIds?: number[];
      seedMovieInput?: string;
      refreshToken?: string;
      seenTmdbIds?: number[];
    }) => {
      const requestId = ++latestRequestId.current;
      setLoading(true);
      setError(null);

      const request = {
        moods: options?.moods ?? selectedMoods,
        runtimePreference: options?.runtimePreference ?? runtimePreference,
        releaseEras: options?.releaseEras ?? selectedReleaseEras,
        limit: options?.limit ?? limit,
        refreshToken: options?.refreshToken,
        starterGenres: isAuthenticated ? undefined : options?.starterGenres ?? starterGenres,
        starterKeywords: isAuthenticated ? undefined : options?.starterKeywords ?? starterKeywords,
        seedTmdbIds: isAuthenticated ? undefined : options?.seedTmdbIds ?? seedTmdbIds,
        seenTmdbIds: options?.seenTmdbIds ?? [],
      };
      setLastRefreshToken(request.refreshToken);

      try {
        const data = isAuthenticated
          ? await getRecommendations(request)
          : await getColdStartRecommendations(request);
        // A newer request has started, so these films must not be shown or counted as seen.
        if (requestId !== latestRequestId.current) return;
        const nextSeenTmdbIds = Array.from(new Set([
          ...(request.seenTmdbIds ?? []),
          ...data.map((recommendation) => recommendation.tmdbId),
        ])).slice(-50);
        sessionSeenTmdbIds.current = nextSeenTmdbIds;
        setResults(data);
        persistState({
          authenticated: isAuthenticated,
          selectedMoods: request.moods,
          runtimePreference: request.runtimePreference,
          selectedReleaseEras: request.releaseEras,
          limit: request.limit,
          starterGenres: request.starterGenres ?? [],
          starterKeywords: request.starterKeywords ?? [],
          seedMovieInput: options?.seedMovieInput ?? seedMovieInput,
          results: data,
          refreshToken: request.refreshToken,
          seenTmdbIds: nextSeenTmdbIds,
        });
        setFeedback(null);
      } catch (loadError) {
        if (requestId !== latestRequestId.current) return;
        setResults([]);
        setError(loadError);
        setFeedback({
          tone: "error",
          title: "Recommendation request failed",
          message: getErrorMessage(loadError, "AtlasWatch couldn't finish building your shortlist."),
        });
      } finally {
        if (requestId === latestRequestId.current) setLoading(false);
      }
    },
    [isAuthenticated, limit, runtimePreference, seedMovieInput, seedTmdbIds, selectedMoods, selectedReleaseEras, starterGenres, starterKeywords]
  );

  useEffect(() => {
    if (!sessionStateReady) return;
    // This effect runs again once the deferred seed text catches up. Loading or using up
    // the restore flag before then would replace a restored shortlist.
    if (deferredSeedMovieInput !== seedMovieInput) return;
    if (skipRestoredAutoLoad.current) {
      skipRestoredAutoLoad.current = false;
      return;
    }
    void loadRecommendations({
      moods: selectedMoods,
      runtimePreference,
      releaseEras: selectedReleaseEras,
      limit,
      starterGenres,
      starterKeywords,
      seedTmdbIds,
      seedMovieInput,
      refreshToken: (visitToken.current ??= createRefreshToken()),
      seenTmdbIds: sessionSeenTmdbIds.current,
    });
  }, [deferredSeedMovieInput, isAuthenticated, limit, loadRecommendations, runtimePreference, seedMovieInput, seedTmdbIds, selectedMoods, selectedReleaseEras, sessionStateReady, starterGenres, starterKeywords]);

  useEffect(() => {
    if (!feedback) return;
    const id = window.setTimeout(() => setFeedback(null), 4200);
    return () => window.clearTimeout(id);
  }, [feedback]);

  const resetFilters = () => {
    setSelectedMoods(["any"]);
    setRuntimePreference("any");
    setSelectedReleaseEras(["any"]);
    setLimit(5);
    setStarterGenres([]);
    setStarterKeywords([]);
    setSeedMovieInput("");
    setLastRefreshToken(undefined);
    sessionSeenTmdbIds.current = [];
    visitToken.current = createRefreshToken();
    void loadRecommendations({
      refreshToken: visitToken.current,
      moods: ["any"],
      runtimePreference: "any",
      releaseEras: ["any"],
      limit: 5,
      starterGenres: [],
      starterKeywords: [],
      seedTmdbIds: [],
      seedMovieInput: "",
      seenTmdbIds: [],
    });
  };

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    await loadRecommendations({
      moods: selectedMoods,
      runtimePreference,
      releaseEras: selectedReleaseEras,
      limit,
      starterGenres,
      starterKeywords,
      seedTmdbIds,
      seedMovieInput,
      refreshToken: createRefreshToken(),
      seenTmdbIds: sessionSeenTmdbIds.current,
    });
  };

  const toggleMood = (value: RecommendationMood) => {
    setSelectedMoods((current) => {
      if (value === "any") {
        return ["any"];
      }

      const withoutAny = current.filter((item) => item !== "any");
      if (withoutAny.includes(value)) {
        const next = withoutAny.filter((item) => item !== value);
        return next.length > 0 ? next : ["any"];
      }

      // Mirrors the server-side cap. Blending more than this is not a
      // meaningful request and the API rejects it.
      if (withoutAny.length >= MAX_SELECTED_MOODS) {
        return current;
      }

      return [...withoutAny, value];
    });
  };

  const toggleReleaseEra = (value: RecommendationReleaseEra) => {
    setSelectedReleaseEras((current) => {
      if (value === "any") {
        return ["any"];
      }

      const withoutAny = current.filter((item) => item !== "any");
      if (withoutAny.includes(value)) {
        const next = withoutAny.filter((item) => item !== value);
        return next.length > 0 ? next : ["any"];
      }
      return [...withoutAny, value];
    });
  };

  const toggleStarterGenre = (genre: string) => {
    setStarterGenres((current) => {
      if (current.includes(genre)) {
        return current.filter((item) => item !== genre);
      }
      if (current.length >= 5) {
        return current;
      }
      return [...current, genre];
    });
  };

  const toggleStarterKeyword = (keyword: string) => {
    setStarterKeywords((current) => {
      if (current.includes(keyword)) {
        return current.filter((item) => item !== keyword);
      }
      if (current.length >= 10) {
        return current;
      }
      return [...current, keyword];
    });
  };

  const topPick = results[0];
  const remainingPicks = results.slice(1);

  if (error && !loading) {
    const copy = getRecommendationErrorCopy(error);
    return (
      <div className="app-page space-y-6">
        <StatusPanel
          title={copy.title}
          description={copy.description}
          tone="error"
          actionLabel={copy.actionLabel}
          onAction={() => {
            if (copy.action === "retry") {
              void loadRecommendations({
                refreshToken: lastRefreshToken,
                seenTmdbIds: sessionSeenTmdbIds.current,
              });
            } else {
              router.push(copy.action);
            }
          }}
          secondaryLabel="Browse movies"
          onSecondaryAction={() => router.push("/homepage")}
        />
      </div>
    );
  }

  const nothingChosen =
    selectedMoods.includes("any") && runtimePreference === "any" && selectedReleaseEras.includes("any");
  const hintCount = starterGenres.length + starterKeywords.length + seedTmdbIds.length;

  return (
    <div className="app-page !pt-10">
      {feedback && (
        <FeedbackBanner
          tone={feedback.tone}
          title={feedback.title}
          message={feedback.message}
          onDismiss={() => setFeedback(null)}
        />
      )}

      <div className="enter mx-auto mb-12 max-w-3xl text-center sm:mb-16">
        <h1 className="app-display">What are you in the mood for?</h1>
        <p className="mx-auto mt-5 max-w-xl text-lg leading-7 text-muted">
          {isAuthenticated
            ? "Answer what you like. Your ratings, reviews and watchlist help put the list in order."
            : "Answer what you like and the list changes with you. No account needed."}
        </p>
      </div>

      <div className="grid items-start gap-12 lg:grid-cols-[minmax(0,25rem)_minmax(0,1fr)] xl:gap-16">
        <form onSubmit={handleSubmit} className="app-card on-soft enter space-y-9 p-5 sm:p-7" style={{ "--delay": "90ms" } as React.CSSProperties}>
          <fieldset>
            <legend className="app-heading">Mood</legend>
            <p className="mt-2 text-sm leading-5 text-muted">
              Up to {MAX_SELECTED_MOODS}. Moods are matched by each film&apos;s genres, keywords and plot summary, so some films will be missed or feel off.
            </p>
            <div className="mt-4 flex flex-wrap gap-2">
              {MOOD_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  title={option.description}
                  aria-pressed={selectedMoods.includes(option.value)}
                  onClick={() => toggleMood(option.value)}
                  className="app-chip"
                >
                  {option.label}
                </button>
              ))}
            </div>
          </fieldset>

          <fieldset>
            <legend className="app-heading">Length</legend>
            <div className="mt-4 flex flex-wrap gap-2">
              {RUNTIME_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  title={option.description}
                  aria-pressed={runtimePreference === option.value}
                  onClick={() => setRuntimePreference(option.value)}
                  className="app-chip"
                >
                  {option.label}
                </button>
              ))}
            </div>
          </fieldset>

          <fieldset>
            <legend className="app-heading">Era</legend>
            <p className="mt-2 text-sm leading-5 text-muted">Only films from the eras you choose are shown.</p>
            <div className="mt-4 flex flex-wrap gap-2">
              {RELEASE_ERA_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  onClick={() => toggleReleaseEra(option.value)}
                  aria-pressed={selectedReleaseEras.includes(option.value)}
                  className="app-chip"
                >
                  {option.label}
                </button>
              ))}
            </div>
          </fieldset>

          <fieldset>
            <legend className="app-heading">How many films</legend>
            <div className="mt-4 flex flex-wrap gap-2">
              {[3, 5, 7, 10].map((option) => (
                <button
                  key={option}
                  type="button"
                  aria-pressed={limit === option}
                  onClick={() => setLimit(option)}
                  className="app-chip min-w-12"
                >
                  {option}
                </button>
              ))}
            </div>
          </fieldset>

          {!isAuthenticated && (
            <details className="group/hints border-t border-line pt-6">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-3 rounded-lg [&::-webkit-details-marker]:hidden">
                <span className="app-heading">
                  More hints{hintCount > 0 && <span className="text-muted"> ({hintCount})</span>}
                </span>
                <svg
                  className="h-5 w-5 transition-transform duration-300 group-open/hints:rotate-180"
                  fill="none"
                  viewBox="0 0 24 24"
                  stroke="currentColor"
                  strokeWidth={2}
                  aria-hidden="true"
                >
                  <path strokeLinecap="round" strokeLinejoin="round" d="M6 9l6 6 6-6" />
                </svg>
              </summary>

              <div className="mt-7 space-y-8">
                <fieldset>
                  <legend className="font-medium">Genres</legend>
                  <p className="mt-1 text-sm text-muted">{starterGenres.length} of 5 chosen</p>
                  <div className="mt-3 flex flex-wrap gap-2">
                    {STARTER_GENRE_OPTIONS.map((genre) => (
                      <button
                        key={genre}
                        type="button"
                        aria-pressed={starterGenres.includes(genre)}
                        onClick={() => toggleStarterGenre(genre)}
                        className="app-chip"
                      >
                        {formatStarterLabel(genre)}
                      </button>
                    ))}
                  </div>
                </fieldset>

                <fieldset>
                  <legend className="font-medium">Themes</legend>
                  <p className="mt-1 text-sm text-muted">{starterKeywords.length} of 10 chosen</p>
                  <div className="mt-3 flex flex-wrap gap-2">
                    {STARTER_KEYWORD_OPTIONS.map((keyword) => (
                      <button
                        key={keyword}
                        type="button"
                        aria-pressed={starterKeywords.includes(keyword)}
                        onClick={() => toggleStarterKeyword(keyword)}
                        className="app-chip"
                      >
                        {formatStarterLabel(keyword)}
                      </button>
                    ))}
                  </div>
                </fieldset>

                <div>
                  <label className="font-medium" htmlFor="starter-seed-movies">
                    Films you already like
                  </label>
                  <p className="mt-1 text-sm leading-5 text-muted">
                    Paste up to five AtlasWatch film links or TMDB numbers, separated by commas.
                  </p>
                  <input
                    id="starter-seed-movies"
                    type="text"
                    value={seedMovieInput}
                    onChange={(event) => setSeedMovieInput(event.target.value)}
                    placeholder="Links or numbers"
                    className="field-input mt-3"
                  />
                  {seedTmdbIds.length > 0 && (
                    <p className="mt-2 text-sm text-muted">Using: {seedTmdbIds.join(", ")}</p>
                  )}
                </div>
              </div>
            </details>
          )}

          <div className="flex flex-wrap gap-3">
            <button type="submit" disabled={loading} className="btn-primary flex-1">
              {loading ? "Finding films..." : "Show me others"}
            </button>
            <button type="button" onClick={resetFilters} disabled={loading} className="btn-secondary">
              Reset
            </button>
          </div>
        </form>

        <div className="min-w-0">
          <p className="sr-only" role="status">{resultSummary}</p>

          {loading ? (
            <section aria-busy="true">
              <h2 className="app-section-title">Finding your films</h2>
              <p className="mt-3 max-w-xl leading-6 text-muted">
                {nothingChosen ? "An open mix, until you choose a mood." : `For ${selectionSummary}.`}
              </p>
              <div className="mt-8 grid gap-6 sm:grid-cols-[14rem_1fr] sm:gap-8">
                <div className="skeleton-block aspect-[2/3] !rounded-3xl" />
                <div className="space-y-4 pt-2">
                  <div className="skeleton-block h-10 w-3/4" />
                  <div className="skeleton-block h-4 w-40" />
                  <div className="skeleton-block h-4 w-full" />
                  <div className="skeleton-block h-4 w-5/6" />
                </div>
              </div>
              <div className="mt-10 grid gap-x-8 gap-y-6 xl:grid-cols-2">
                <div className="skeleton-block h-40" />
                <div className="skeleton-block h-40" />
              </div>
            </section>
          ) : results.length === 0 ? (
            <StatusPanel
              title="No films fit all of your answers"
              description={`AtlasWatch found nothing for ${selectionSummary}, and we'd rather say so than show films that don't match. Try another decade or length, or another vibe.`}
              actionLabel="Reset filters"
              onAction={resetFilters}
              secondaryLabel={isAuthenticated ? "Browse movies" : "Sign in"}
              onSecondaryAction={() => router.push(isAuthenticated ? "/homepage" : "/login")}
            />
          ) : (
            <section>
              <div className="enter">
                <h2 className="app-section-title">
                  {results.length === 1 ? "One film for you" : `${results.length} films for you`}
                </h2>
                <p className="mt-3 max-w-2xl leading-6 text-muted">
                  {results.length < limit ? (
                    resultSummary
                  ) : (
                    <>
                      {nothingChosen ? "You haven't chosen anything yet, so this is an open mix." : `For ${selectionSummary}.`}
                      {!isAuthenticated && (
                        <>
                          {" "}
                          <Link href="/login" className="tap-link text-ink underline underline-offset-2">
                            Log in
                          </Link>{" "}
                          to include your own ratings and watchlist.
                        </>
                      )}
                    </>
                  )}
                </p>
              </div>

              {topPick && (
                <article
                  key={topPick.tmdbId}
                  className="enter mt-9 grid gap-6 sm:grid-cols-[14rem_1fr] sm:gap-8 xl:grid-cols-[18rem_1fr]"
                  style={{ "--delay": "80ms" } as React.CSSProperties}
                >
                  <Link
                    href={`/movie/${topPick.tmdbId}`}
                    prefetch={false}
                    tabIndex={-1}
                    aria-hidden="true"
                    className="group block w-52 sm:w-auto"
                  >
                    <div className="media aspect-[2/3] rounded-3xl">
                      <RemoteImage
                        src={posterUrl(topPick.posterPath, "w500")}
                        fallbackSrc={POSTER_PLACEHOLDER}
                        alt=""
                        className="zoom-img h-full w-full object-cover"
                      />
                    </div>
                  </Link>

                  <div className="min-w-0">
                    <h3 className="text-[2rem] font-semibold leading-[1.05] tracking-[-0.032em] xl:text-[2.6rem]">
                      <Link href={`/movie/${topPick.tmdbId}`} prefetch={false}>
                        {topPick.movieTitle}
                      </Link>
                    </h3>
                    <p className="mt-3 text-muted">{pickFacts(topPick)}</p>
                    <p className="mt-4 line-clamp-5 leading-[1.55]">
                      {topPick.movieOverview || "No overview is available for this movie yet."}
                    </p>
                    <Reasons reasons={topPick.reasons} />
                    <div className="mt-7 flex flex-wrap gap-3">
                      <button
                        type="button"
                        onClick={() => router.push(`/movie/${topPick.tmdbId}`)}
                        className="btn-primary"
                      >
                        Open film
                      </button>
                      {topPick.onWatchlist && isAuthenticated && (
                        <button type="button" onClick={() => router.push("/watchlist")} className="btn-secondary">
                          On your watchlist
                        </button>
                      )}
                    </div>
                  </div>
                </article>
              )}

              {remainingPicks.length > 0 && (
                <div className="mt-14 grid gap-x-10 gap-y-10 xl:grid-cols-2">
                  {remainingPicks.map((pick, index) => (
                    <Reveal key={pick.tmdbId} delay={(index % 2) * 70}>
                      <article>
                        <Link
                          href={`/movie/${pick.tmdbId}`}
                          prefetch={false}
                          className="group grid grid-cols-[7rem_1fr] gap-5 rounded-2xl sm:grid-cols-[8.5rem_1fr]"
                        >
                          <div className="media aspect-[2/3] self-start rounded-2xl">
                            <RemoteImage
                              src={posterUrl(pick.posterPath, "w342")}
                              fallbackSrc={POSTER_PLACEHOLDER}
                              alt=""
                              className="zoom-img h-full w-full object-cover"
                              loading="lazy"
                            />
                          </div>
                          <div className="min-w-0">
                            <h3 className="app-heading">{pick.movieTitle}</h3>
                            <p className="mt-2 text-sm leading-5 text-muted">{pickFacts(pick)}</p>
                            {pick.onWatchlist && <span className="app-pill mt-3">On your watchlist</span>}
                            <Reasons reasons={pick.reasons} />
                          </div>
                        </Link>
                      </article>
                    </Reveal>
                  ))}
                </div>
              )}
            </section>
          )}
        </div>
      </div>
    </div>
  );
}
