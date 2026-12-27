"use client";

interface Props {
  title: string;
  description: string;
  tone?: "default" | "error" | "success";
  actionLabel?: string;
  onAction?: () => void;
  secondaryLabel?: string;
  onSecondaryAction?: () => void;
  compact?: boolean;
}

export default function StatusPanel({
  title,
  description,
  tone = "default",
  actionLabel,
  onAction,
  secondaryLabel,
  onSecondaryAction,
  compact = false,
}: Props) {
  return (
    <div
      role={tone === "error" ? "alert" : undefined}
      className={`app-card on-soft enter flex flex-col items-center text-center ${
        compact ? "px-6 py-10" : "px-6 py-20 sm:py-28"
      }`}
    >
      <h2 className={compact ? "app-heading" : "app-section-title max-w-2xl"}>{title}</h2>
      <p className={`mt-3 max-w-xl leading-6 text-muted ${compact ? "text-[0.9375rem]" : ""}`}>{description}</p>

      {(actionLabel || secondaryLabel) && (
        <div className="mt-7 flex flex-wrap justify-center gap-3 empty:hidden">
          {actionLabel && onAction && (
            <button type="button" onClick={onAction} className="btn-primary">
              {actionLabel}
            </button>
          )}
          {secondaryLabel && onSecondaryAction && (
            <button type="button" onClick={onSecondaryAction} className="btn-secondary">
              {secondaryLabel}
            </button>
          )}
        </div>
      )}
    </div>
  );
}
