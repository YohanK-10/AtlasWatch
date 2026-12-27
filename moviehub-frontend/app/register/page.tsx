"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import AuthShell from "@/components/AuthShell";
import PasswordField from "@/components/PasswordField";
import { getErrorMessage, register } from "@/lib/api";

export default function Register() {
  const [formData, setFormData] = useState({ email: '', username: '', password: '' });
  const [formDataCp, setFormDataCp] = useState({ confirmPassword: '' });
  const [passwordError, setPasswordError] = useState('');
  const [emailError, setEmailError] = useState('')
  const [confirmPasswordError, setConfirmPasswordError] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const router = useRouter();

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    try {
      const passwordError = checkPassword(formData.password);
      const confirmError = validateConfirmPassword(formData.password, formDataCp.confirmPassword);
      const emailErr = validateEmail(formData.email)

      setPasswordError(passwordError);
      setConfirmPasswordError(confirmError);
      setEmailError(emailErr)

      if (passwordError || confirmError || emailErr) {
        return; // Prevent submission if errors exist
      }

      setSubmitting(true);
      await register(formData.email, formData.username, formData.password);
      router.push(`/verify?email=${encodeURIComponent(formData.email)}`);
    } catch (err) {
      setError(getErrorMessage(err, "Registration failed. Please try again."));
      setSubmitting(false);
    }
  };

  useEffect(() => {
    const confirmErr = validateConfirmPassword(formData.password, formDataCp.confirmPassword);
    setConfirmPasswordError(confirmErr);
  }, [formData.password, formDataCp.confirmPassword]);

  const checkPassword = (pwd: string): string => {
    if (pwd.length == 0) return ''; // No error if empty

    if (pwd.length < 8 ||
      !/[A-Z]/.test(pwd) ||
      !/[a-z]/.test(pwd) ||
      !/\d/.test(pwd) ||
      !/[!@#$%^&*()]/.test(pwd)) {
      return "Password must be at least 8 characters and contain at least one uppercase and lowercase letter, one digit and one special character";
    }
    return "";
  };

  const validateConfirmPassword = (password: string, confirmPassword: string): string => {
    if (!confirmPassword || !password) return ''; // No error if empty

    if (password !== confirmPassword) {
      return "The passwords you entered do not match";
    }
    return "";
  };

  const validateEmail = (emailAddress: string): string => {
    if (!emailAddress) return "";

    const normalizedEmail = emailAddress.trim();
    const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

    if (!emailPattern.test(normalizedEmail)) {
      return "Enter a valid email address.";
    }

    return "";
  }

  return (
    <AuthShell
      title="Create your account"
      subtitle={
        <>
          Already have one?{" "}
          <Link href="/login" className="tap-link font-medium text-ink">
            Log in
          </Link>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-3">
        <input
          className="field-input"
          id="username"
          type="text"
          placeholder="Username"
          aria-label="Username"
          autoCapitalize="none"
          autoComplete="username"
          autoCorrect="off"
          value={formData.username}
          onChange={(e) => setFormData({ ...formData, username: e.target.value })}
          required
        />
        <div>
          <input
            className="field-input"
            id="email"
            type="text"
            inputMode="email"
            placeholder="Email"
            aria-label="Email"
            aria-invalid={Boolean(emailError)}
            aria-describedby={emailError ? "email-note" : undefined}
            autoCapitalize="none"
            autoComplete="email"
            autoCorrect="off"
            value={formData.email}
            onChange={(e) => {
              const v = e.target.value;
              setFormData({ ...formData, email: v });
              if (v.length == 0) setEmailError(validateEmail(v));
            }}
            onBlur={() => setEmailError(validateEmail(formData.email))}
            required
          />
          {emailError && <p id="email-note" role="alert" className="field-error">{emailError}</p>}
        </div>
        <PasswordField
          id="password"
          label="Password"
          autoComplete="new-password"
          error={passwordError}
          hint="At least 8 characters, with upper and lower case, a number and a symbol."
          value={formData.password}
          onChange={(e) => {
            const newPassword = e.target.value;
            setFormData((prev) => ({ ...prev, password: newPassword }));
            // While typing, only clear an error. Showing one waits until the field is left.
            if (passwordError) setPasswordError(checkPassword(newPassword));
          }}
          onBlur={() => setPasswordError(checkPassword(formData.password))}
          required
        />
        <PasswordField
          id="confirmpassword"
          label="Confirm password"
          autoComplete="new-password"
          error={confirmPasswordError}
          value={formDataCp.confirmPassword}
          onChange={(e) => setFormDataCp({ confirmPassword: e.target.value })}
          required
        />
        {error && <p role="alert" className="field-error">{error}</p>}
        <button type="submit" disabled={submitting} className="btn-primary w-full !min-h-14">
          {submitting ? "Creating account..." : "Sign up"}
        </button>
      </form>
    </AuthShell>
  );
}
