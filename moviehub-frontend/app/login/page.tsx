"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import AuthShell from "@/components/AuthShell";
import PasswordField from "@/components/PasswordField";
import { ApiError, login } from "@/lib/api";

function getLoginErrorMessage(error: unknown) {
  if (error instanceof ApiError) {
    if (error.kind === "network") {
      return "We couldn't reach AtlasWatch right now. Make sure the backend is running and try again.";
    }

    if (error.status === 401 || error.status === 404) {
      return "Invalid login credentials. The username/email and password you entered are not valid.";
    }

    if (error.status === 403) {
      return "Your account is not verified yet. Check your email for the verification code and try again.";
    }

    if (error.status === 429) {
      return error.message;
    }
  }

  return "We couldn't log you in right now. Please try again.";
}

export default function LoginPage() {
  const [formData, setFormData] = useState({ loginInfo: "", password: "" });
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const router = useRouter();

  useEffect(() => {
    setError("");
  }, [formData.loginInfo, formData.password]);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setSubmitting(true);
    try {
      await login(formData.loginInfo, formData.password);
      router.push("/homepage");
      router.refresh();
    } catch (err) {
      setError(getLoginErrorMessage(err));
      setSubmitting(false);
    }
  };

  return (
    <AuthShell
      title="Good to see you again"
      subtitle={
        <>
          New here?{" "}
          <Link href="/register" className="tap-link font-medium text-ink">
            Create an account
          </Link>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-3">
        <input
          className="field-input"
          id="emailOrUsername"
          type="text"
          placeholder="Email or username"
          aria-label="Email or username"
          autoCapitalize="none"
          autoComplete="username"
          autoCorrect="off"
          value={formData.loginInfo}
          onChange={(event) => setFormData({ ...formData, loginInfo: event.target.value })}
          required
        />
        <PasswordField
          id="password"
          label="Password"
          autoComplete="current-password"
          value={formData.password}
          onChange={(event) => setFormData({ ...formData, password: event.target.value })}
          required
        />
        {error && <p role="alert" className="field-error">{error}</p>}
        <button type="submit" disabled={submitting} className="btn-primary w-full !min-h-14">
          {submitting ? "Logging in..." : "Log in"}
        </button>
      </form>
      <p className="mt-6 text-center">
        <Link href="/password-reset" className="tap-link text-muted transition-colors hover:text-ink">
          Forgot password?
        </Link>
      </p>
    </AuthShell>
  );
}
