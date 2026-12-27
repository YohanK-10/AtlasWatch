"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import AuthShell from "@/components/AuthShell";
import PasswordField from "@/components/PasswordField";
import {
  confirmPasswordReset,
  getErrorMessage,
  requestPasswordReset,
} from "@/lib/api";

export default function PasswordResetPage() {
  const [email, setEmail] = useState("");
  const [resetCode, setResetCode] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [passwordError, setPasswordError] = useState("");
  const [confirmPasswordError, setConfirmPasswordError] = useState("");
  const [message, setMessage] = useState<{ text: string; ok: boolean } | null>(null);
  const [error, setError] = useState("");
  const [codeSent, setCodeSent] = useState(false);
  const [sending, setSending] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [cooldown, setCooldown] = useState(0);
  const router = useRouter();

  useEffect(() => {
    if (cooldown === 0) return;
    const id = window.setInterval(() => setCooldown((value) => value - 1), 1000);
    return () => window.clearInterval(id);
  }, [cooldown]);

  useEffect(() => {
    setError("");
  }, [email, resetCode, newPassword, confirmPassword]);

  useEffect(() => {
    setConfirmPasswordError(validateConfirmPassword(newPassword, confirmPassword));
  }, [newPassword, confirmPassword]);

  const checkPassword = (password: string): string => {
    if (!password) return "";

    if (
      password.length < 8 ||
      !/[A-Z]/.test(password) ||
      !/[a-z]/.test(password) ||
      !/\d/.test(password) ||
      !/[!@#$%^&*()]/.test(password)
    ) {
      return "Password must be at least 8 characters and contain at least one uppercase and lowercase letter, one digit and one special character";
    }

    return "";
  };

  const validateConfirmPassword = (password: string, confirmation: string): string => {
    if (!password || !confirmation) return "";
    return password === confirmation ? "" : "The passwords you entered do not match";
  };

  const handleSendCode = async (event: React.FormEvent) => {
    event.preventDefault();
    setSending(true);
    setMessage(null);
    setError("");

    try {
      await requestPasswordReset(email);
      setCodeSent(true);
      setCooldown(30);
      setMessage({
        text: "If an account exists for that email, a password reset code has been sent.",
        ok: true,
      });
    } catch (err) {
      setError(getErrorMessage(err, "We couldn't start the password reset flow."));
    } finally {
      setSending(false);
    }
  };

  const handleResetPassword = async (event: React.FormEvent) => {
    event.preventDefault();
    const nextPasswordError = checkPassword(newPassword);
    const nextConfirmPasswordError = validateConfirmPassword(newPassword, confirmPassword);

    setPasswordError(nextPasswordError);
    setConfirmPasswordError(nextConfirmPasswordError);

    if (nextPasswordError || nextConfirmPasswordError) {
      return;
    }

    setResetting(true);
    setMessage(null);
    setError("");

    try {
      await confirmPasswordReset(email, resetCode, newPassword);
      setMessage({ text: "Password reset successfully. You can log in with your new password now.", ok: true });
      window.setTimeout(() => router.push("/login"), 1200);
    } catch (err) {
      setError(getErrorMessage(err, "We couldn't reset your password."));
    } finally {
      setResetting(false);
    }
  };

  return (
    <AuthShell title="Reset your password" subtitle="We'll email you a code, then you choose a new password.">
      <form onSubmit={handleSendCode} className="space-y-3">
        <input
          id="reset-email"
          type="email"
          value={email}
          onChange={(event) => setEmail(event.target.value)}
          placeholder="Email"
          aria-label="Email"
          autoComplete="email"
          className="field-input"
          required
        />
        <button
          type="submit"
          disabled={sending || !email.trim() || cooldown > 0}
          className={`w-full !min-h-14 ${codeSent ? "btn-secondary" : "btn-primary"}`}
        >
          {cooldown > 0 ? `Resend in ${cooldown}s` : sending ? "Sending code..." : codeSent ? "Resend code" : "Send reset code"}
        </button>
      </form>

      <form onSubmit={handleResetPassword} className="mt-8 space-y-3 border-t border-line pt-8">
        <input
          id="reset-code"
          type="text"
          inputMode="numeric"
          autoComplete="one-time-code"
          value={resetCode}
          onChange={(event) => setResetCode(event.target.value)}
          placeholder="6-digit code"
          aria-label="Reset code"
          className="field-input"
          required
        />
        <PasswordField
          id="new-password"
          label="New password"
          autoComplete="new-password"
          error={passwordError}
          hint="At least 8 characters, with upper and lower case, a number and a symbol."
          value={newPassword}
          onChange={(event) => {
            const nextPassword = event.target.value;
            setNewPassword(nextPassword);
            setPasswordError(checkPassword(nextPassword));
          }}
          required
        />
        <PasswordField
          id="confirm-password"
          label="Confirm new password"
          autoComplete="new-password"
          error={confirmPasswordError}
          value={confirmPassword}
          onChange={(event) => setConfirmPassword(event.target.value)}
          required
        />
        <button
          type="submit"
          disabled={
            resetting ||
            !email.trim() ||
            !resetCode.trim() ||
            !newPassword.trim() ||
            !confirmPassword.trim() ||
            Boolean(passwordError) ||
            Boolean(confirmPasswordError)
          }
          className="btn-primary w-full !min-h-14"
        >
          {resetting ? "Resetting..." : "Reset password"}
        </button>
      </form>

      {message && (
        <p role="status" className={`mt-4 text-center text-sm leading-5 ${message.ok ? "text-success" : "text-danger"}`}>
          {message.text}
        </p>
      )}
      {error && <p role="alert" className="mt-4 text-center text-sm text-danger">{error}</p>}

      <p className="mt-6 text-center">
        <Link href="/login" className="tap-link text-muted transition-colors hover:text-ink">
          Back to log in
        </Link>
      </p>
    </AuthShell>
  );
}
