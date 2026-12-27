"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useAuth } from "@/components/AuthProvider";
import FeedbackBanner from "@/components/FeedbackBanner";
import RemoteImage from "@/components/RemoteImage";
import Reveal from "@/components/Reveal";
import StatusPanel from "@/components/StatusPanel";
import { WatchlistSkeleton } from "@/components/Skeletons";
import {
  ApiError,
  getErrorMessage,
  getWatchlist,
  removeFromWatchlist,
  updateWatchlistStatus,
} from "@/lib/api";
import {
  POSTER_PLACEHOLDER,
  posterUrl,
  type WatchlistResponse,
  type WatchlistStatus,
} from "@/lib/types";

const TABS: { label: string; value: WatchlistStatus | "ALL" }[] = [
  { label: "All", value: "ALL" },
  { label: "Plan to watch", value: "PLAN_TO_WATCH" },
  { label: "Watched", value: "WATCHED" },
];

const STATUS_OPTIONS: { label: string; value: WatchlistStatus }[] = [
  { label: "Plan to watch", value: "PLAN_TO_WATCH" },
  { label: "Watched", value: "WATCHED" },
];

interface FeedbackState {
  tone: "success" | "error" | "info";
  title: string;
  message: string;
}

function getWatchlistErrorCopy(error: unknown) {
  if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
    return {
      title: "Sign in to view your watchlist",
      description:
        "Your watchlist is only available when you're signed in. Log in again to see your saved movies.",
      actionLabel: "Go to login",
      action: "/login",
    };
  }

  if (error instanceof ApiError && error.kind === "network") {
    return {
      title: "We couldn't load your watchlist",
      description:
        "AtlasWatch couldn't reach the backend just now. Make sure the app is running and try again.",
      actionLabel: "Retry",
      action: "retry",
    };
  }

  return {
    title: "We couldn't load your watchlist",
    description:
      "The request completed with an unexpected error. Retry the request or head back to the homepage.",
    actionLabel: "Retry",
    action: "retry",
  };
}

export default function WatchlistPage() {
  const { isAuthenticated } = useAuth();
  const [items, setItems] = useState<WatchlistResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [activeTab, setActiveTab] = useState<WatchlistStatus | "ALL">("ALL");
  const [error, setError] = useState<unknown>(null);
  const [pendingItemId, setPendingItemId] = useState<number | null>(null);
  const [feedback, setFeedback] = useState<FeedbackState | null>(null);
  const router = useRouter();

  const loadWatchlist = async () => {
    setLoading(true);
    setError(null);

    try {
      const data = await getWatchlist();
      setItems(data);
    } catch (loadError) {
      setItems([]);
      setError(loadError);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!isAuthenticated) {
      setLoading(false);
      setItems([]);
      setError(null);
      return;
    }

    void loadWatchlist();
  }, [isAuthenticated]);

  useEffect(() => {
    if (!feedback) return;
    const id = window.setTimeout(() => setFeedback(null), 4200);
    return () => window.clearTimeout(id);
  }, [feedback]);

  const filtered = useMemo(
    () => (activeTab === "ALL" ? items : items.filter((item) => item.status === activeTab)),
    [activeTab, items]
  );

  const handleStatusChange = async (id: number, status: WatchlistStatus) => {
    setPendingItemId(id);

    try {
      const updated = await updateWatchlistStatus(id, status);
      setItems((current) => current.map((item) => (item.id === id ? updated : item)));
      setFeedback({
        tone: "success",
        title: "Watchlist updated",
        message: `This movie is now marked as ${STATUS_OPTIONS.find((option) => option.value === status)?.label?.toLowerCase()}.`,
      });
    } catch (updateError) {
      if (updateError instanceof ApiError && updateError.status === 404) {
        setItems((current) => current.filter((item) => item.id !== id));
        setFeedback({
          tone: "info",
          title: "No longer in your watchlist",
          message: "This movie was already removed, perhaps in another tab.",
        });
        return;
      }
      setFeedback({
        tone: "error",
        title: "Status update failed",
        message: getErrorMessage(updateError, "The watchlist status could not be updated."),
      });
    } finally {
      setPendingItemId(null);
    }
  };

  const handleRemove = async (id: number) => {
    setPendingItemId(id);

    try {
      try {
        await removeFromWatchlist(id);
      } catch (removeError) {
        // Already gone, for example after a double-click: that is what was asked for.
        if (!(removeError instanceof ApiError && removeError.status === 404)) throw removeError;
      }
      setItems((current) => current.filter((item) => item.id !== id));
      setFeedback({
        tone: "success",
        title: "Removed from watchlist",
        message: "The movie has been removed from your saved titles.",
      });
    } catch (removeError) {
      setFeedback({
        tone: "error",
        title: "Remove failed",
        message: getErrorMessage(removeError, "The movie could not be removed from your watchlist."),
      });
    } finally {
      setPendingItemId(null);
    }
  };

  const formatDate = (iso: string) =>
    new Date(iso).toLocaleDateString("en-US", {
      year: "numeric",
      month: "short",
      day: "numeric",
    });

  if (loading) {
    return <WatchlistSkeleton />;
  }

  if (!isAuthenticated) {
    return (
      <div className="app-page">
        <StatusPanel
          title="Sign in to view your watchlist"
          description="Your watchlist is private. Log in to manage saved movies, statuses, and removals."
          tone="error"
          actionLabel="Go to login"
          onAction={() => router.push("/login")}
          secondaryLabel="Create account"
          onSecondaryAction={() => router.push("/register")}
        />
      </div>
    );
  }

  if (error) {
    const copy = getWatchlistErrorCopy(error);
    return (
      <div className="app-page">
        <StatusPanel
          title={copy.title}
          description={copy.description}
          tone="error"
          actionLabel={copy.actionLabel}
          onAction={() => {
            if (copy.action === "retry") {
              void loadWatchlist();
            } else {
              router.push(copy.action);
            }
          }}
          secondaryLabel="Browse homepage"
          onSecondaryAction={() => router.push("/homepage")}
        />
      </div>
    );
  }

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

      <div className="enter flex flex-col gap-6 sm:flex-row sm:items-end sm:justify-between">
        <h1 className="app-title">Your watchlist</h1>
        <button type="button" onClick={() => router.push("/pick-for-me")} className="btn-primary w-fit">
          Pick a film for me
        </button>
      </div>

      <div role="group" aria-label="Show films by status" className="no-scrollbar -mx-5 mb-10 mt-8 flex gap-1 overflow-x-auto px-5 sm:mx-0 sm:px-0">
        {TABS.map((tab) => {
          const count =
            tab.value === "ALL"
              ? items.length
              : items.filter((item) => item.status === tab.value).length;

          return (
            <button
              key={tab.value}
              type="button"
              aria-pressed={activeTab === tab.value}
              onClick={() => setActiveTab(tab.value)}
              className="app-tab shrink-0"
            >
              {tab.label} <span className="ml-1 text-muted">{count}</span>
            </button>
          );
        })}
      </div>

      {items.length === 0 ? (
        <StatusPanel
          title="Nothing saved yet"
          description="Open any film and add it here, so you remember what to watch next."
          actionLabel="Discover movies"
          onAction={() => router.push("/homepage")}
          secondaryLabel="Search titles"
          onSecondaryAction={() => router.push("/search")}
        />
      ) : filtered.length === 0 ? (
        <StatusPanel
          title="Nothing in this section yet"
          description={`You do have saved movies, but none of them are marked as ${TABS.find((tab) => tab.value === activeTab)?.label.toLowerCase()}.`}
          actionLabel="Show all"
          onAction={() => setActiveTab("ALL")}
        />
      ) : (
        <div className="poster-grid">
          {filtered.map((item, index) => {
            const isPending = pendingItemId === item.id;

            return (
              <Reveal key={item.id} delay={(index % 6) * 45}>
                <article className={`transition-opacity duration-300 ${isPending ? "opacity-50" : ""}`}>
                  <Link href={`/movie/${item.tmdbId}`} prefetch={false} className="group block rounded-2xl">
                    <div className="media aspect-[2/3] rounded-2xl">
                      <RemoteImage
                        src={posterUrl(item.posterPath, "w342")}
                        fallbackSrc={POSTER_PLACEHOLDER}
                        alt=""
                        className="zoom-img h-full w-full object-cover"
                        loading="lazy"
                      />
                    </div>
                    <h2 className="mt-3 line-clamp-2 text-[0.9375rem] font-medium leading-5">{item.movieTitle}</h2>
                  </Link>
                  <p className="mt-1 text-sm text-muted">Added {formatDate(item.addedAt)}</p>

                  <select
                    value={item.status}
                    aria-label={`Status of ${item.movieTitle}`}
                    onChange={(event) =>
                      void handleStatusChange(item.id, event.target.value as WatchlistStatus)
                    }
                    disabled={isPending}
                    className="field-select mt-3"
                  >
                    {STATUS_OPTIONS.map((option) => (
                      <option key={option.value} value={option.value}>
                        {option.label}
                      </option>
                    ))}
                  </select>
                  <button
                    type="button"
                    onClick={() => void handleRemove(item.id)}
                    disabled={isPending}
                    aria-label={`Remove ${item.movieTitle} from your watchlist`}
                    className="btn-danger mt-1 w-full !min-h-10 !py-2"
                  >
                    Remove
                  </button>
                </article>
              </Reveal>
            );
          })}
        </div>
      )}
    </div>
  );
}
