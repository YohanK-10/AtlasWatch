"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useAuth } from "@/components/AuthProvider";
import FeedbackBanner from "@/components/FeedbackBanner";
import RemoteImage from "@/components/RemoteImage";
import Reveal from "@/components/Reveal";
import StarRating from "@/components/StarRating";
import StatusPanel from "@/components/StatusPanel";
import { MovieDetailsSkeleton } from "@/components/Skeletons";
import {
  addToWatchlist,
  ApiError,
  createReview,
  getErrorMessage,
  getMovieDetails,
  getMyReviewByMovie,
  getReviewSummaryByMovie,
  getReviewsByMovie,
  updateReview,
} from "@/lib/api";
import {
  BACKDROP_PLACEHOLDER,
  POSTER_PLACEHOLDER,
  backdropUrl,
  posterUrl,
  type MovieResponse,
  type ReviewResponse,
  type ReviewSummaryResponse,
  type WatchlistStatus,
} from "@/lib/types";

type FeedbackTone = "success" | "error" | "info";

interface FeedbackState {
  tone: FeedbackTone;
  title: string;
  message: string;
}

function movieErrorCopy(error: unknown) {
  if (error instanceof ApiError && error.kind === "network") {
    return {
      title: "Movie details can't reach the backend",
      description: "Make sure the backend is running and try again.",
    };
  }

  if (error instanceof ApiError && error.status === 404) {
    return {
      title: "This movie could not be found",
      description: "The link may be wrong, or the film may have been removed.",
    };
  }

  if (error instanceof ApiError && error.status === 503) {
    return { title: "This film can't be loaded right now", description: error.message };
  }

  return {
    title: "We couldn't load this movie",
    description: "Try again, or head back to the homepage.",
  };
}

function reviewErrorCopy(error: unknown) {
  if (error instanceof ApiError && error.kind === "network") {
    return "AtlasWatch could not reach the backend API.";
  }

  if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
    return "Your session is not authenticated for this action.";
  }

  return "Reviews could not be loaded right now.";
}

function formatDate(value: string) {
  return new Date(value).toLocaleDateString("en-US", {
    year: "numeric",
    month: "short",
    day: "numeric",
  });
}

function distributionRows(summary: ReviewSummaryResponse | null) {
  return Array.from({ length: 10 }, (_, index) => {
    const rating = 10 - index;
    return {
      rating,
      count: summary?.ratingDistribution?.[rating] ?? 0,
    };
  });
}

export default function MovieDetailPage() {
  const { tmdbId } = useParams<{ tmdbId: string }>();
  const router = useRouter();
  const { isAuthenticated } = useAuth();
  const id = Number(tmdbId);

  const [movie, setMovie] = useState<MovieResponse | null>(null);
  const [movieLoading, setMovieLoading] = useState(true);
  const [movieError, setMovieError] = useState<unknown>(null);

  const [reviews, setReviews] = useState<ReviewResponse[]>([]);
  const [reviewSummary, setReviewSummary] = useState<ReviewSummaryResponse | null>(null);
  const [myReview, setMyReview] = useState<ReviewResponse | null>(null);
  const [reviewsLoading, setReviewsLoading] = useState(true);
  const [reviewsError, setReviewsError] = useState<unknown>(null);
  const [showSpoilers, setShowSpoilers] = useState<Set<number>>(new Set());

  const [ratingInput, setRatingInput] = useState(0);
  const [reviewText, setReviewText] = useState("");
  const [reviewSpoiler, setReviewSpoiler] = useState(false);
  const [editorMode, setEditorMode] = useState<"closed" | "composer" | "inline">("closed");
  const [isRatingsSnapshotExpanded, setIsRatingsSnapshotExpanded] = useState(false);
  const [ratingError, setRatingError] = useState("");
  const [reviewError, setReviewError] = useState("");
  const [savingRating, setSavingRating] = useState(false);
  const [savingReview, setSavingReview] = useState(false);

  const [watchlistAdded, setWatchlistAdded] = useState(false);
  const [watchlistLoading, setWatchlistLoading] = useState(false);
  const watchlistRequest = useRef(false);
  const [feedback, setFeedback] = useState<FeedbackState | null>(null);

  const syncComposer = useCallback((review: ReviewResponse | null) => {
    setRatingInput(review?.rating ?? 0);
    setReviewText(review?.reviewText ?? "");
    setReviewSpoiler(review?.containsSpoilers ?? false);
  }, []);

  const loadReviewData = useCallback(async (nextMyReview?: ReviewResponse | null) => {
    if (!Number.isFinite(id)) {
      return;
    }

    setReviewsLoading(true);
    setReviewsError(null);

    try {
      const [communityReviews, summary, ownReview] = await Promise.all([
        getReviewsByMovie(id),
        getReviewSummaryByMovie(id),
        nextMyReview !== undefined
          ? Promise.resolve(nextMyReview)
          : isAuthenticated
            ? getMyReviewByMovie(id)
            : Promise.resolve(null),
      ]);

      setReviews(communityReviews);
      setReviewSummary(summary);
      setMyReview(ownReview);
      syncComposer(ownReview);
    } catch (error) {
      setReviews([]);
      setReviewSummary(null);
      setMyReview(null);
      setReviewsError(error);
    } finally {
      setReviewsLoading(false);
    }
  }, [id, isAuthenticated, syncComposer]);

  useEffect(() => {
    if (!feedback) return;
    const timeoutId = window.setTimeout(() => setFeedback(null), 4200);
    return () => window.clearTimeout(timeoutId);
  }, [feedback]);

  useEffect(() => {
    if (!Number.isFinite(id)) {
      setMovie(null);
      setMovieError(new ApiError("Invalid movie id", { status: 404, kind: "http" }));
      setMovieLoading(false);
      return;
    }

    let active = true;
    setMovieLoading(true);
    setMovieError(null);
    setReviewsError(null);
    setRatingError("");
    setReviewError("");
    setShowSpoilers(new Set());
    setEditorMode("closed");

    void getMovieDetails(id)
      .then((data) => {
        if (active) setMovie(data);
      })
      .catch((error) => {
        if (active) {
          setMovie(null);
          setMovieError(error);
        }
      })
      .finally(() => {
        if (active) setMovieLoading(false);
      });

    void loadReviewData();

    return () => {
      active = false;
    };
  }, [id, isAuthenticated, loadReviewData]);

  const movieFacts = useMemo(() => {
    if (!movie) return [];

    const hours = movie.runtime ? Math.floor(movie.runtime / 60) : 0;
    const mins = movie.runtime ? movie.runtime % 60 : 0;

    return [
      { label: "Release year", value: movie.releaseDate ? movie.releaseDate.split("-")[0] : "Unknown" },
      { label: "Runtime", value: movie.runtime ? (hours > 0 ? `${hours}h ${mins}m` : `${mins}m`) : "Unknown" },
    ];
  }, [movie]);

  const hasOwnWrittenReview = Boolean(myReview?.hasReviewText);
  const isInlineEditingOwnReview = editorMode === "inline" && hasOwnWrittenReview;
  const rows = useMemo(() => distributionRows(reviewSummary), [reviewSummary]);
  const maxBucket = Math.max(...rows.map((row) => row.count), 1);

  const closeEditor = useCallback(() => {
    setEditorMode("closed");
    setRatingError("");
    setReviewError("");
    syncComposer(myReview);
  }, [myReview, syncComposer]);

  const openInlineEditor = useCallback(() => {
    syncComposer(myReview);
    setRatingError("");
    setReviewError("");
    setEditorMode("inline");
  }, [myReview, syncComposer]);

  const openComposer = useCallback(() => {
    syncComposer(myReview);
    setRatingError("");
    setReviewError("");
    setEditorMode("composer");
  }, [myReview, syncComposer]);

  const saveReviewRecord = async (
    payload: { rating: number; reviewText?: string; containsSpoilers?: boolean },
    success: FeedbackState
  ) => {
    const body = {
      tmdbId: id,
      rating: payload.rating,
      reviewText: payload.reviewText ?? "",
      containsSpoilers: payload.containsSpoilers ?? false,
    };

    let saved: ReviewResponse;
    if (myReview) {
      saved = await updateReview(myReview.id, body);
    } else {
      try {
        saved = await createReview(body);
      } catch (error) {
        // A double-click or another tab saved a rating first, so change that one instead.
        if (!(error instanceof ApiError && error.status === 409)) throw error;
        const existing = await getMyReviewByMovie(id);
        if (!existing) throw error;
        // Saving only a rating must not wipe a review written there.
        const keepText = !body.reviewText && existing.reviewText;
        saved = await updateReview(existing.id, {
          ...body,
          reviewText: keepText || body.reviewText,
          containsSpoilers: keepText ? existing.containsSpoilers : body.containsSpoilers,
        });
      }
    }
    await loadReviewData(saved);
    setFeedback(success);
    return saved;
  };

  const handleRatingSelection = async (nextRating: number) => {
    if (nextRating === 0 || savingRating) {
      return;
    }

    setRatingInput(nextRating);
    setSavingRating(true);
    setRatingError("");

    try {
      await saveReviewRecord(
        {
          rating: nextRating,
          reviewText: myReview?.reviewText ?? "",
          containsSpoilers: myReview?.hasReviewText ? myReview.containsSpoilers : false,
        },
        {
          tone: "success",
          title: myReview ? "Rating updated" : "Rating saved",
          message: "Your score is now counted in the movie's rating breakdown.",
        }
      );
    } catch (error) {
      const message =
        error instanceof ApiError && (error.status === 401 || error.status === 403)
          ? "Your session is not authenticated for rating changes."
          : getErrorMessage(error, "We couldn't save your rating.");

      setRatingError(message);
      setFeedback({ tone: "error", title: "Rating not saved", message });
    } finally {
      setSavingRating(false);
    }
  };

  const handleSubmitReview = async (event: React.FormEvent) => {
    event.preventDefault();

    if (ratingInput === 0) {
      setReviewError("Choose a rating before posting your review.");
      return;
    }

    if (!reviewText.trim()) {
      setReviewError("Write a review, or just save the rating on its own.");
      return;
    }

    setSavingReview(true);
    setReviewError("");

    try {
      await saveReviewRecord(
        {
          rating: ratingInput,
          reviewText: reviewText.trim(),
          containsSpoilers: reviewSpoiler,
        },
        {
          tone: "success",
          title: hasOwnWrittenReview ? "Review updated" : "Review posted",
          message: hasOwnWrittenReview ? "Your updated review is now live." : "Your review is now visible on the movie page.",
        }
      );
      setEditorMode("closed");
    } catch (error) {
      const message =
        error instanceof ApiError && (error.status === 401 || error.status === 403)
          ? "Your session is not authenticated for review changes."
          : getErrorMessage(error, "The review could not be saved.");

      setReviewError(message);
      setFeedback({ tone: "error", title: "Review not saved", message });
    } finally {
      setSavingReview(false);
    }
  };

  const handleAddToWatchlist = async (status: WatchlistStatus) => {
    // The button is disabled only after the next draw, so a fast second click could still get here.
    if (watchlistRequest.current) return;
    watchlistRequest.current = true;
    setWatchlistLoading(true);

    try {
      await addToWatchlist({ tmdbId: id, status });
      setWatchlistAdded(true);
      setFeedback({
        tone: "success",
        title: status === "WATCHED" ? "Marked as watched" : "Added to watchlist",
        message: status === "WATCHED"
          ? "This movie is now in your watched list."
          : "You can manage it later from your watchlist page.",
      });
    } catch (error) {
      const message =
        error instanceof ApiError && (error.status === 401 || error.status === 403)
          ? "Your session is not authenticated for watchlist changes."
          : getErrorMessage(error, "The movie was not added to your watchlist.");

      if (error instanceof ApiError && error.status === 409) {
        setWatchlistAdded(true);
        setFeedback({
          tone: "info",
          title: "Already in your watchlist",
          message: "AtlasWatch already has this movie saved in your watchlist.",
        });
      } else {
        setFeedback({ tone: "error", title: "Couldn't update watchlist", message });
      }
    } finally {
      watchlistRequest.current = false;
      setWatchlistLoading(false);
    }
  };

  const toggleSpoiler = (reviewId: number) => {
    setShowSpoilers((current) => {
      const next = new Set(current);
      if (next.has(reviewId)) next.delete(reviewId);
      else next.add(reviewId);
      return next;
    });
  };

  if (movieLoading) {
    return <MovieDetailsSkeleton />;
  }

  if (movieError || !movie) {
    const copy = movieErrorCopy(movieError);
    return (
      <div className="app-page">
        <StatusPanel
          title={copy.title}
          description={copy.description}
          tone="error"
          actionLabel="Go back"
          onAction={() => router.back()}
          secondaryLabel="Browse homepage"
          onSecondaryAction={() => router.push("/homepage")}
        />
      </div>
    );
  }

  const reviewFields = (
    <>
      <textarea
        value={reviewText}
        onChange={(event) => setReviewText(event.target.value)}
        rows={5}
        placeholder="What worked, what didn't, and would you recommend it?"
        aria-label="Your review"
        className="field-textarea"
        autoFocus
      />
      <label className="flex cursor-pointer items-center gap-3 px-1 text-[0.9375rem]">
        <input
          type="checkbox"
          checked={reviewSpoiler}
          onChange={(event) => setReviewSpoiler(event.target.checked)}
          className="h-5 w-5 accent-[#0d0d0d]"
        />
        This review contains spoilers
      </label>
      {reviewError && <p role="alert" className="field-error">{reviewError}</p>}
      <div className="flex flex-wrap gap-3">
        <button type="submit" disabled={savingReview} className="btn-primary">
          {savingReview ? "Saving..." : hasOwnWrittenReview ? "Update review" : "Post review"}
        </button>
        <button type="button" onClick={closeEditor} className="btn-secondary">
          Cancel
        </button>
      </div>
    </>
  );

  const facts = [
    ...movieFacts.map((fact) => ({ ...fact, value: fact.value === "Unknown" ? "Not known" : fact.value })),
    { label: "TMDB score", value: movie.rating > 0 ? `${movie.rating.toFixed(1)} / 10` : "Unrated" },
    {
      label: "AtlasWatch score",
      value: reviewSummary?.averageRating != null ? `${reviewSummary.averageRating.toFixed(1)} / 10` : "No ratings yet",
    },
  ];
  const writtenCount = reviewSummary?.writtenReviewCount ?? reviews.length;
  const ratingCount = reviewSummary?.totalRatings ?? 0;

  return (
    <div className="app-page">
      {feedback && (
        <FeedbackBanner
          tone={feedback.tone}
          title={feedback.title}
          message={feedback.message}
          onDismiss={() => setFeedback(null)}
        />
      )}

      <button type="button" onClick={() => router.back()} className="btn-ghost -ml-1 mb-4 !min-h-10 !px-1">
        <svg className="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2} aria-hidden="true">
          <path strokeLinecap="round" strokeLinejoin="round" d="M15 19l-7-7 7-7" />
        </svg>
        Back
      </button>

      <section className="grid gap-10 lg:grid-cols-[minmax(0,26rem)_minmax(0,1fr)] lg:gap-16">
        <div className="enter media mx-auto aspect-[2/3] w-full max-w-[17rem] self-start rounded-3xl sm:max-w-[22rem] lg:max-w-none">
          <RemoteImage
            src={posterUrl(movie.posterPath)}
            fallbackSrc={POSTER_PLACEHOLDER}
            alt={`${movie.movieTitle} poster`}
            className="h-full w-full object-cover"
          />
        </div>

        <div className="enter min-w-0 lg:pt-8" style={{ "--delay": "90ms" } as React.CSSProperties}>
          <h1 className="app-title">{movie.movieTitle}</h1>

          {movie.genres.length > 0 && (
            <div className="mt-6 flex flex-wrap gap-2">
              {movie.genres.map((genre) => (
                <span key={genre} className="app-pill">
                  {genre}
                </span>
              ))}
            </div>
          )}

          <p className="mt-6 max-w-2xl text-lg leading-[1.55]">
            {movie.movieOverview || "No overview was provided for this title."}
          </p>

          <div className="mt-8 flex flex-wrap gap-3">
            {!isAuthenticated ? (
              <button type="button" onClick={() => router.push("/login")} className="btn-primary">
                Log in to save this film
              </button>
            ) : !watchlistAdded ? (
              <>
                <button
                  type="button"
                  onClick={() => void handleAddToWatchlist("PLAN_TO_WATCH")}
                  disabled={watchlistLoading}
                  className="btn-primary"
                >
                  Add to watchlist
                </button>
                <button
                  type="button"
                  onClick={() => void handleAddToWatchlist("WATCHED")}
                  disabled={watchlistLoading}
                  className="btn-secondary"
                >
                  Mark as watched
                </button>
              </>
            ) : (
              <button type="button" onClick={() => router.push("/watchlist")} className="btn-secondary">
                <svg className="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2.4} aria-hidden="true">
                  <path strokeLinecap="round" strokeLinejoin="round" d="M5 13l4 4L19 7" />
                </svg>
                Saved in your watchlist
              </button>
            )}
          </div>

          <dl className="mt-12 grid grid-cols-2 gap-x-6 gap-y-7 border-t border-line pt-7 xl:grid-cols-4">
            {facts.map((fact) => (
              <div key={fact.label}>
                <dt className="text-sm text-muted">{fact.label}</dt>
                <dd className="mt-1 text-lg font-medium tracking-[-0.022em]">{fact.value}</dd>
              </div>
            ))}
          </dl>
        </div>
      </section>

      {movie.backdropPath && (
        <Reveal className="mt-16 lg:mt-24">
          <div className="media aspect-[16/10] rounded-3xl sm:aspect-[21/9]">
            <RemoteImage
              src={backdropUrl(movie.backdropPath)}
              fallbackSrc={BACKDROP_PLACEHOLDER}
              alt=""
              className="h-full w-full object-cover"
              loading="lazy"
            />
          </div>
        </Reveal>
      )}

      <section className="mt-16 grid gap-14 lg:mt-24 lg:grid-cols-[minmax(0,1fr)_minmax(0,26rem)] lg:gap-20">
        <div className="min-w-0">
          <h2 className="app-section-title">Reviews</h2>
          <p className="mt-3 text-muted">
            {reviewsLoading
              ? "Loading reviews..."
              : `${writtenCount} written review${writtenCount === 1 ? "" : "s"}, ${ratingCount} rating${ratingCount === 1 ? "" : "s"}`}
          </p>

          <div className="mt-8">
            {reviewsLoading ? (
              <div className="space-y-4">
                <div className="skeleton-block h-28" />
                <div className="skeleton-block h-28" />
              </div>
            ) : reviewsError ? (
              <StatusPanel
                compact
                tone="error"
                title="Reviews unavailable"
                description={reviewErrorCopy(reviewsError)}
                actionLabel="Retry"
                onAction={() => void loadReviewData()}
              />
            ) : reviews.length === 0 ? (
              <StatusPanel
                compact
                title="No written reviews yet"
                description={
                  isAuthenticated
                    ? "Seen it? Say what you thought."
                    : "Sign in if you want to leave the first one."
                }
                actionLabel={isAuthenticated && !hasOwnWrittenReview ? "Write the first review" : undefined}
                onAction={isAuthenticated && !hasOwnWrittenReview ? openComposer : undefined}
              />
            ) : (
              <div className="divide-y divide-line border-y border-line">
                {reviews.map((review) => {
                  const spoilerHidden = review.containsSpoilers && !showSpoilers.has(review.id);
                  const isOwnReview = myReview?.id === review.id;

                  return (
                    <article key={review.id} className="py-7">
                      <div className="flex items-start justify-between gap-4">
                        <div className="flex min-w-0 items-center gap-3">
                          <div
                            aria-hidden="true"
                            className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-chip font-medium"
                          >
                            {review.username[0]?.toUpperCase()}
                          </div>
                          <div className="min-w-0">
                            <p className="truncate font-medium">{review.username}</p>
                            <p className="text-sm text-muted">
                              {formatDate(review.createdAt)}
                              {review.edited ? " (edited)" : ""}
                            </p>
                          </div>
                        </div>

                        <div className="flex shrink-0 items-center gap-2">
                          {isOwnReview && (
                            <button
                              type="button"
                              onClick={openInlineEditor}
                              className="flex h-9 w-9 items-center justify-center rounded-full bg-chip transition-colors hover:bg-chip-strong"
                              aria-label="Edit your review"
                            >
                              <svg className="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2} aria-hidden="true">
                                <path strokeLinecap="round" strokeLinejoin="round" d="M4 20h4L19 9l-4-4L4 16v4z" />
                              </svg>
                            </button>
                          )}
                          <span className="app-pill">{review.rating} / 10</span>
                        </div>
                      </div>

                      <div className="mt-4">
                        {isOwnReview && isInlineEditingOwnReview ? (
                          <form onSubmit={handleSubmitReview} className="space-y-4">
                            {reviewFields}
                          </form>
                        ) : spoilerHidden ? (
                          <button
                            type="button"
                            onClick={() => toggleSpoiler(review.id)}
                            className="btn-secondary !min-h-10 !py-2"
                          >
                            Contains spoilers. Show review
                          </button>
                        ) : (
                          <p className="whitespace-pre-line break-words leading-[1.6]">{review.reviewText}</p>
                        )}
                      </div>
                    </article>
                  );
                })}
              </div>
            )}
          </div>
        </div>

        <aside className="space-y-5 self-start">
          <div className="app-card on-soft p-6 sm:p-7">
            <h2 className="app-heading">Your rating</h2>

            {!isAuthenticated ? (
              <>
                <p className="mt-2 leading-6 text-muted">Log in to rate this film or review it.</p>
                <div className="mt-5 flex flex-wrap gap-3">
                  <button type="button" onClick={() => router.push("/login")} className="btn-primary">
                    Log in
                  </button>
                  <button type="button" onClick={() => router.push("/register")} className="btn-secondary">
                    Sign up
                  </button>
                </div>
              </>
            ) : (
              <>
                <p className="mt-2 leading-6 text-muted" aria-live="polite">
                  {savingRating
                    ? "Saving your rating..."
                    : ratingInput > 0
                      ? `You gave it ${ratingInput} out of 10.`
                      : "Tap a star to rate it. You don't have to write anything."}
                </p>
                <div className="-ml-0.5 mt-4">
                  <StarRating
                    value={ratingInput}
                    max={10}
                    onChange={(nextRating) => void handleRatingSelection(nextRating)}
                    size="lg"
                    disabled={savingRating}
                  />
                </div>
                {ratingError && <p role="alert" className="field-error">{ratingError}</p>}

                {hasOwnWrittenReview ? (
                  !isInlineEditingOwnReview && (
                    <button type="button" onClick={openInlineEditor} className="btn-secondary mt-6">
                      Edit your review
                    </button>
                  )
                ) : editorMode === "composer" ? (
                  <form onSubmit={handleSubmitReview} className="enter mt-6 space-y-4">
                    {reviewFields}
                  </form>
                ) : (
                  <button type="button" onClick={openComposer} className="btn-secondary mt-6">
                    Write a review
                  </button>
                )}
              </>
            )}
          </div>

          <div className="app-card on-soft p-6 sm:p-7">
            <div className="flex items-baseline justify-between gap-4">
              <h2 className="app-heading">All ratings</h2>
              <p className="text-2xl font-medium tracking-[-0.032em]">
                {reviewSummary?.averageRating != null ? reviewSummary.averageRating.toFixed(1) : "-"}
              </p>
            </div>
            <button
              type="button"
              onClick={() => setIsRatingsSnapshotExpanded((current) => !current)}
              aria-expanded={isRatingsSnapshotExpanded}
              className="btn-secondary mt-5"
            >
              {isRatingsSnapshotExpanded ? "Hide breakdown" : "Show breakdown"}
            </button>

            {isRatingsSnapshotExpanded && (
              <div className="enter mt-6 space-y-2.5">
                {rows.map((row) => (
                  <div key={row.rating} className="grid grid-cols-[1.5rem_1fr_2rem] items-center gap-3 text-sm">
                    <span>{row.rating}</span>
                    <div className="h-2 overflow-hidden rounded-full bg-chip-strong">
                      <div className="h-full rounded-full bg-ink" style={{ width: `${(row.count / maxBucket) * 100}%` }} />
                    </div>
                    <span className="text-right text-muted">{row.count}</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </aside>
      </section>
    </div>
  );
}
