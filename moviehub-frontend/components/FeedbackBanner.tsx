"use client";

interface Props {
  title: string;
  message: string;
  tone?: "success" | "error" | "info";
  onDismiss?: () => void;
}

/** A short message that floats above the page, so nothing on the page jumps. */
export default function FeedbackBanner({
  title,
  message,
  tone = "info",
  onDismiss,
}: Props) {
  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-5 z-[60] flex justify-center px-4">
      <div
        role={tone === "error" ? "alert" : "status"}
        className="toast pointer-events-auto flex w-full max-w-md items-start gap-3 rounded-3xl bg-ink px-5 py-4 text-white shadow-[var(--shadow-float)]"
      >
        <span
          aria-hidden="true"
          className={`mt-1.5 h-2 w-2 shrink-0 rounded-full ${
            tone === "error" ? "bg-[#ff8a80]" : tone === "success" ? "bg-[#7ddba3]" : "bg-white/60"
          }`}
        />
        <div className="min-w-0 flex-1">
          <p className="text-[0.9375rem] font-medium">{title}</p>
          <p className="mt-0.5 text-sm leading-5 text-white/70">{message}</p>
        </div>
        {onDismiss && (
          <button
            type="button"
            onClick={onDismiss}
            className="-mr-2 -mt-1 rounded-full p-2 text-white/60 transition hover:text-white focus-visible:outline-white"
            aria-label="Dismiss message"
          >
            <svg className="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={2} aria-hidden="true">
              <path strokeLinecap="round" strokeLinejoin="round" d="M6 18L18 6M6 6l12 12" />
            </svg>
          </button>
        )}
      </div>
    </div>
  );
}
