package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.exceptions.TooManyAttemptsException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Limits failed logins and emailed codes. Counts live in PostgreSQL, so they survive a
 * restart and keep working when Redis is down.
 *
 * An attempt is counted before it is made and given back if it succeeds. Counting
 * afterwards would let many parallel guesses through before the first one was recorded.
 */
@Service
@RequiredArgsConstructor
public class AttemptLimiter {
    static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    /** One person mistyping. Counted per address, so a stranger's guesses do not lock out the owner. */
    static final int LOGINS_PER_ACCOUNT_AND_ADDRESS = 10;
    /** One address trying many accounts. Higher, because a household or office shares an address. */
    static final int LOGINS_PER_ADDRESS = 50;
    /** One account guessed from many addresses. */
    static final int LOGINS_PER_ACCOUNT = 100;

    static final Duration EMAIL_WINDOW = Duration.ofHours(1);
    static final int EMAILS_PER_RECIPIENT = 5;
    static final int EMAILS_PER_ADDRESS = 20;

    private static final Duration KEEP_FOR = Duration.ofHours(2);

    private final JdbcTemplate jdbc;

    /** Must run before the password is checked, so a refused guess reveals nothing. */
    public void claimLogin(String account, String address) {
        String from = network(address);
        if (!claim(loginPairKey(account, from), LOGINS_PER_ACCOUNT_AND_ADDRESS, LOGIN_WINDOW)
                || !claim(loginAddressKey(from), LOGINS_PER_ADDRESS, LOGIN_WINDOW)
                || !claim(loginAccountKey(account), LOGINS_PER_ACCOUNT, LOGIN_WINDOW)) {
            throw new TooManyAttemptsException(
                    "Too many failed sign-in attempts. Please wait 15 minutes, or reset your password.");
        }
    }

    public void loginSucceeded(String account, String address) {
        String from = network(address);
        jdbc.update("DELETE FROM attempt_counter WHERE counter_key = ?", loginPairKey(account, from));
        giveBack(loginAddressKey(from));
        giveBack(loginAccountKey(account));
    }

    /** Refuses unknown recipients in the same way, so the limit does not reveal who has an account. */
    public void claimEmail(String recipient, String address) {
        if (!claim(emailAddressKey(address), EMAILS_PER_ADDRESS, EMAIL_WINDOW)
                || !claim(emailRecipientKey(recipient), EMAILS_PER_RECIPIENT, EMAIL_WINDOW)) {
            throw new TooManyAttemptsException(
                    "Too many codes were requested. Use the newest one in your inbox, or wait an hour.");
        }
    }

    /** A failed delivery should not use up the visitor's allowance. */
    public void emailFailed(String recipient, String address) {
        giveBack(emailAddressKey(address));
        giveBack(emailRecipientKey(recipient));
    }

    @Scheduled(fixedDelayString = "PT1H")
    public void deleteOldCounters() {
        jdbc.update("DELETE FROM attempt_counter WHERE since < ?", LocalDateTime.now().minus(KEEP_FOR));
    }

    /** One statement, so parallel attempts cannot all read the same old count. */
    private boolean claim(String key, int limit, Duration window) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStart = now.minus(window);
        return jdbc.update("""
                INSERT INTO attempt_counter AS c (counter_key, attempts, since) VALUES (?, 1, ?)
                ON CONFLICT (counter_key) DO UPDATE
                SET attempts = CASE WHEN c.since <= ? THEN 1 ELSE c.attempts + 1 END,
                    since = CASE WHEN c.since <= ? THEN excluded.since ELSE c.since END
                WHERE c.since <= ? OR c.attempts < ?
                """, key, now, windowStart, windowStart, windowStart, limit) == 1;
    }

    private void giveBack(String key) {
        jdbc.update("UPDATE attempt_counter SET attempts = attempts - 1 WHERE counter_key = ? AND attempts > 0", key);
    }

    private static String loginPairKey(String account, String network) {
        return "login:" + network + ":" + account;
    }

    private static String loginAddressKey(String network) {
        return "login-from:" + network;
    }

    private static String loginAccountKey(String account) {
        return "login-to:" + account;
    }

    private static String emailAddressKey(String address) {
        return "email-from:" + network(address);
    }

    private static String emailRecipientKey(String recipient) {
        return "email-to:" + recipient.toLowerCase(Locale.ROOT);
    }

    /** IPv6 visitors usually control a whole /64 block of addresses, so the block counts as one. */
    static String network(String address) {
        if (address == null || !address.contains(":")) {
            return String.valueOf(address);
        }
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress();
            return bytes.length == 4
                    ? InetAddress.getByAddress(bytes).getHostAddress()
                    : HexFormat.of().formatHex(Arrays.copyOf(bytes, 8));
        } catch (UnknownHostException e) {
            return address;
        }
    }
}
