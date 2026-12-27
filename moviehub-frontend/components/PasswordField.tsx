"use client";

import { useState } from "react";
import type { InputHTMLAttributes } from "react";

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, "type"> & {
  id: string;
  label: string;
  error?: string;
  hint?: string;
};

export default function PasswordField({ id, label, error, hint, ...props }: Props) {
  const [visible, setVisible] = useState(false);
  const noteId = error || hint ? `${id}-note` : undefined;

  return (
    <div>
      <div className="relative">
        <input
          {...props}
          id={id}
          type={visible ? "text" : "password"}
          placeholder={label}
          aria-label={label}
          aria-invalid={Boolean(error)}
          aria-describedby={noteId}
          autoCapitalize="none"
          className="field-input !pr-14"
        />
        <button
          type="button"
          className="absolute inset-y-0 right-2 my-auto flex h-10 w-10 items-center justify-center rounded-full text-muted transition-colors hover:text-ink"
          onClick={() => setVisible((current) => !current)}
          aria-label={visible ? "Hide password" : "Show password"}
        >
          <svg className="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={1.8} aria-hidden="true">
            <path strokeLinecap="round" strokeLinejoin="round" d="M12 5c-5 0-9 3-10.500 7C3 16 7 19 12 19s9-3 10.500-7C21 8 17 5 12 5z" />
            <circle cx="12" cy="12" r="3" />
            {!visible && <path strokeLinecap="round" d="M4 4l16 16" />}
          </svg>
        </button>
      </div>
      {error ? (
        <p id={noteId} role="alert" className="field-error">{error}</p>
      ) : (
        hint && <p id={noteId} className="mt-2 px-1 text-sm leading-5 text-muted">{hint}</p>
      )}
    </div>
  );
}
