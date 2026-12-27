"use client"

import React, {useEffect, useState} from "react";
import Link from "next/link";
import {useRouter} from "next/navigation";
import AuthShell from "@/components/AuthShell";
import { getErrorMessage, resendVerificationCode, verifyEmail } from "@/lib/api";

export default function Verify() { // 🔑 keep the name Pascal-cased

    const [message, setMessage] = useState<{ text: string; ok: boolean } | null>(null); // message is initialized to null
    const [cooldown, setCooldown] = useState(0);
    const [verificationData, setVerificationData] = useState({ verificationCode: "" });
    const [email, setEmail] = useState("");
    const [error, setError] = useState("");
    const router = useRouter();

    useEffect(() => {
        const queryParams = new URLSearchParams(window.location.search);
        const emailParams = queryParams.get("email");
        if (emailParams) {
            setEmail(decodeURIComponent(emailParams));
        } else {
            setError("Email missing. Please restart registration.");
        }
    }, []);

    const submitCode = async (e: React.FormEvent) => {
        e.preventDefault();
        try {
            setError("");
            await verifyEmail(email, verificationData.verificationCode);
            router.push("/login");
        } catch (err) {
            setError(getErrorMessage(err, "Verification failed! The code you entered is incorrect"));
        }
    };

    const handleResend = async () => {
        if (!email || cooldown > 0) return;

        try {
            setMessage(null);
            await resendVerificationCode(email);
            setMessage({ text: "Verification code resent!", ok: true });
            setCooldown(30);
        } catch (err) {
            setMessage({ text: getErrorMessage(err, "Could not resend code."), ok: false });
        }
    }

    useEffect(() => {
        if (cooldown === 0) return; // don't start timer
        const id = setInterval(() => setCooldown((t) => t-1), 1000);
        return () => clearInterval(id); //cleanup function.
    }, [cooldown]);

    return (
        <AuthShell title="Check your email" subtitle="We sent you a code. Enter it here to finish signing up.">
            <form onSubmit={submitCode} className="space-y-3">
                <input
                    id="code"
                    type="text"
                    inputMode="numeric"
                    autoComplete="one-time-code"
                    required
                    placeholder="Verification code"
                    aria-label="Verification code"
                    value={verificationData.verificationCode}
                    onChange={(e) =>
                        setVerificationData({ ...verificationData, verificationCode: e.target.value })
                    }
                    className="field-input text-center"
                />
                {error && <p role="alert" className="field-error text-center">{error}</p>}
                <button type="submit" className="btn-primary w-full !min-h-14">
                    Verify email
                </button>
                <button
                    type="button"
                    onClick={handleResend}
                    disabled={cooldown > 0}
                    className="btn-secondary w-full !min-h-14"
                >
                    {cooldown > 0 ? `Resend in ${cooldown}s` : "Resend code"}
                </button>
            </form>

            {message && (
                <p role="status" className={`mt-4 text-center text-sm ${message.ok ? "text-success" : "text-danger"}`}>
                    {message.text}
                </p>
            )}

            <p className="mt-6 text-center">
                <Link href="/register" className="tap-link text-muted transition-colors hover:text-ink">
                    Back to sign up
                </Link>
            </p>
        </AuthShell>
    );
}
