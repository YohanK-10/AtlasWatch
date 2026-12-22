package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.dto.LoginUserDto;
import com.atlasmind.atlaswatch.dto.PasswordResetConfirmDto;
import com.atlasmind.atlaswatch.dto.RegisterUserDto;
import com.atlasmind.atlaswatch.dto.VerifyUserDto;
import com.atlasmind.atlaswatch.exceptions.DuplicateResourceException;
import com.atlasmind.atlaswatch.exceptions.ResourceNotFoundException;
import com.atlasmind.atlaswatch.exceptions.ServiceUnavailableException;
import com.atlasmind.atlaswatch.exceptions.TooManyCodeAttemptsException;
import com.atlasmind.atlaswatch.exceptions.VerificationException;
import com.atlasmind.atlaswatch.exceptions.WeakPasswordException;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.repository.UserRepository;
import com.atlasmind.atlaswatch.util.PasswordValidator;
import jakarta.mail.MessagingException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {
    // Counted per account across all emailed codes, so asking for a new code
    // does not buy more guesses.
    static final int MAX_CODE_ATTEMPTS = 10;
    static final Duration CODE_ATTEMPT_WINDOW = Duration.ofHours(1);

    private final UserRepository userRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final PasswordChangeService passwordChangeService;
    private final AttemptLimiter attemptLimiter;

    public User signUp(RegisterUserDto signUpInfo, String address) {
        if (!PasswordValidator.isStrong(signUpInfo.getPassword())) {
            throw new WeakPasswordException("Password must be at least 8 characters long and contain uppercase, lowercase, number, and symbol.");
        }
        // Optional is a container that may or may not hold a user. Need to unwrap it to check.
        Optional<User> optionalUser1 = userRepository.findByEmail(signUpInfo.getEmail());
        Optional<User> optionalUser2 = userRepository.findByUsername(signUpInfo.getUsername());
        if (optionalUser1.isPresent() && optionalUser2.isPresent()) {
            User userByMail = optionalUser1.get();
            User userByUsername = optionalUser2.get();
            if (userByMail.getId().equals(userByUsername.getId())) {
                if (userByMail.isEnabled()) throw new DuplicateResourceException("This email is already registered and verified. Please log in.");
                userByMail.setPassword(passwordEncoder.encode(signUpInfo.getPassword()));
                return theLogicSendVerificationEmail(userByMail, address);
            } else throw new DuplicateResourceException("Username and email are both taken.");
        } else if (optionalUser1.isPresent()) {
            User userByMail = optionalUser1.get();
            if (userByMail.isEnabled()) throw new DuplicateResourceException("An account with this email already exists!");
            userByMail.setUsername(signUpInfo.getUsername());
            userByMail.setPassword(passwordEncoder.encode(signUpInfo.getPassword()));
            return theLogicSendVerificationEmail(userByMail, address);
        } else if (optionalUser2.isPresent()) {
            throw new DuplicateResourceException("Username is already taken!");
        } else {
            // Hashes the password.
            User user = new User(signUpInfo.getUsername(), signUpInfo.getEmail().toLowerCase(Locale.ROOT), passwordEncoder.encode(signUpInfo.getPassword()));
            return theLogicSendVerificationEmail(user, address); // Returns the saved user object.
        }
    }

    private User theLogicSendVerificationEmail(User theUser, String address) {
        theUser.setVerificationCode(generateVerificationCode());
        theUser.setExpirationTimeOfVerificationCode(LocalDateTime.now().plusMinutes(5));
        theUser.setEnable(false); // To check if the user is allowed to log in and access the system. First need to verify, so set to false.
        sendVerificationEmail(theUser, address);
        return userRepository.save(theUser);
    }

    public User authenticate(LoginUserDto loginInfo, String address) {
        Optional<User> found = userRepository.findByUsername(loginInfo.getLoginInfo())
                .or(() -> userRepository.findByEmail(loginInfo.getLoginInfo()));
        // The id, so that guessing by username and by email share one limit.
        String account = found.map(user -> "id-" + user.getId())
                .orElseGet(() -> "unknown-" + loginInfo.getLoginInfo().toLowerCase(Locale.ROOT));
        attemptLimiter.claimLogin(account, address);

        User user = found.orElseThrow(() -> new BadCredentialsException("Invalid username/email or password."));

        if (!user.isEnabled()) throw new DisabledException("Account is not verified!!");
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken( // This extends a class which implements Authentication.
                loginInfo.getLoginInfo(),
                loginInfo.getPassword()
        ));
        attemptLimiter.loginSucceeded(account, address);
        return user;
    }

    public void verifyUser(VerifyUserDto input) {
        User user = Optional.ofNullable(input.getEmail()).flatMap(userRepository::findByEmail)
                .or(() -> userRepository.findByUsername(input.getUsername()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User",
                        input.getEmail() != null ? "email" : "username",
                        input.getEmail() != null ? input.getEmail() : input.getUsername()
                ));
        if (user.isEnabled()) {
            throw new VerificationException("This account is already verified. Please log in.");
        }
        if (user.getExpirationTimeOfVerificationCode().isBefore(LocalDateTime.now())) {
            throw new VerificationException("The verification code is expired!!");
        }
        claimCodeAttempt(user);
        if (user.getVerificationCode().equals(input.getVerificationCode())) {
            user.setEnable(true);
            user.setVerificationCode(null);
            user.setExpirationTimeOfVerificationCode(null);
            userRepository.save(user);
            userRepository.resetCodeAttempts(user.getId());
        } else {
            throw new VerificationException("Invalid verification code!!");
        }
    }


    public void resendVerificationCode(String email, String address) {
        Optional<User> optionalUser = userRepository.findByEmail(email);
        if(optionalUser.isPresent()) {
            User user = optionalUser.get();
            if (user.isEnabled()) throw new VerificationException("The user was already verified!!");
            user.setVerificationCode(generateVerificationCode());
            user.setExpirationTimeOfVerificationCode(LocalDateTime.now().plusMinutes(5));
            sendVerificationEmail(user, address);
            userRepository.save(user);
        } else {
            throw new ResourceNotFoundException("User", "email", email);
        }
    }

    public void requestPasswordReset(String email, String address) {
        attemptLimiter.claimEmail(email, address);
        userRepository.findByEmail(email).ifPresent(user -> {
            user.setPasswordResetCode(generateVerificationCode());
            user.setExpirationTimeOfPasswordResetCode(LocalDateTime.now().plusMinutes(10));
            sendPasswordResetEmail(user, email, address);
            userRepository.save(user);
        });
    }

    public void resetPassword(PasswordResetConfirmDto input) {
        if (!PasswordValidator.isStrong(input.getNewPassword())) {
            throw new WeakPasswordException("Password must be at least 8 characters long and contain uppercase, lowercase, number, and symbol.");
        }

        User user = userRepository.findByEmail(input.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", input.getEmail()));

        if (user.getPasswordResetCode() == null || user.getExpirationTimeOfPasswordResetCode() == null) {
            throw new VerificationException("No password reset request is active for this email.");
        }

        if (user.getExpirationTimeOfPasswordResetCode().isBefore(LocalDateTime.now())) {
            throw new VerificationException("The password reset code is expired!!");
        }

        claimCodeAttempt(user);
        if (!user.getPasswordResetCode().equals(input.getResetCode())) {
            throw new VerificationException("Invalid password reset code!!");
        }

        user.setPasswordResetCode(null);
        user.setExpirationTimeOfPasswordResetCode(null);
        passwordChangeService.changePassword(user, passwordEncoder.encode(input.getNewPassword()));
        userRepository.resetCodeAttempts(user.getId());
    }

    /** Must run before the code is compared, so a refused guess reveals nothing. */
    private void claimCodeAttempt(User user) {
        LocalDateTime now = LocalDateTime.now();
        int claimed = userRepository.claimCodeAttempt(
                user.getId(), MAX_CODE_ATTEMPTS, now, now.minus(CODE_ATTEMPT_WINDOW));
        if (claimed == 0) {
            throw new TooManyCodeAttemptsException(
                    "Too many incorrect codes. Please wait an hour before trying again.");
        }
    }

    private void sendVerificationEmail(User user, String address) {
        attemptLimiter.claimEmail(user.getEmail(), address);
        String subject = "Account Verification";
        String verificationCode = user.getVerificationCode();
        String htmlMessage = "<!DOCTYPE html>"
                + "<html>"
                + "<head><meta charset=\"UTF-8\"><title>Verify Your Email</title></head>"
                + "<body style=\"font-family: Arial, sans-serif; margin: 0; padding: 0;\">"
                + "  <div style=\"background-color: #f2f2f2; padding: 20px;\">"
                + "    <table align=\"center\" width=\"600\" style=\"background-color: #ffffff; padding: 20px;\">"
                + "      <tr>"
                + "        <td style=\"text-align: center; padding: 20px;\">"
                + "          <h2 style=\"color: #333;\">Verify Your Email</h2>"
                + "          <p style=\"color: #555; font-size: 16px;\">"
                + "            Use the verification code below to verify your email address:"
                + "          </p>"
                + "          <p style=\"font-size: 24px; font-weight: bold; color: #1a73e8; background-color: #f8f9fa; "
                + "                padding: 10px 20px; display: inline-block; border-radius: 5px;\">"
                +             verificationCode
                + "          </p>"
                + "          <p style=\"color: #555; font-size: 14px;\">"
                + "            If you didn't request this, please ignore this email."
                + "          </p>"
                + "        </td>"
                + "      </tr>"
                + "    </table>"
                + "  </div>"
                + "</body>"
                + "</html>";
        deliver(user.getEmail(), subject, htmlMessage, user.getEmail(), address);
    }

    private void sendPasswordResetEmail(User user, String requestedEmail, String address) {
        String subject = "Reset Your Password";
        String resetCode = user.getPasswordResetCode();
        String htmlMessage = "<!DOCTYPE html>"
                + "<html>"
                + "<head><meta charset=\"UTF-8\"><title>Reset Your Password</title></head>"
                + "<body style=\"font-family: Arial, sans-serif; margin: 0; padding: 0;\">"
                + "  <div style=\"background-color: #f2f2f2; padding: 20px;\">"
                + "    <table align=\"center\" width=\"600\" style=\"background-color: #ffffff; padding: 20px;\">"
                + "      <tr>"
                + "        <td style=\"text-align: center; padding: 20px;\">"
                + "          <h2 style=\"color: #333;\">Reset Your Password</h2>"
                + "          <p style=\"color: #555; font-size: 16px;\">"
                + "            Use the password reset code below to choose a new password:"
                + "          </p>"
                + "          <p style=\"font-size: 24px; font-weight: bold; color: #1a73e8; background-color: #f8f9fa; "
                + "                padding: 10px 20px; display: inline-block; border-radius: 5px;\">"
                +             resetCode
                + "          </p>"
                + "          <p style=\"color: #555; font-size: 14px;\">"
                + "            This code expires in 10 minutes. If you didn't request this, you can ignore this email."
                + "          </p>"
                + "        </td>"
                + "      </tr>"
                + "    </table>"
                + "  </div>"
                + "</body>"
                + "</html>";
        deliver(user.getEmail(), subject, htmlMessage, requestedEmail, address);
    }

    /** Fails loudly: a visitor told to check their inbox would wait for a code that never comes. */
    private void deliver(String recipient, String subject, String html, String claimedFor, String address) {
        try {
            emailService.sendVerificationEmail(recipient, subject, html);
        } catch (MailException | MessagingException e) {
            log.error("Could not send '{}' email: {}", subject, e.getMessage());
            attemptLimiter.emailFailed(claimedFor, address);
            throw new ServiceUnavailableException("We couldn't send the email. Please try again in a few minutes.");
        }
    }

    /**
     * Generates a secure, random verification code as a URL-safe Base64 string.
     * @return
     */
    private String generateVerificationCode() {
        byte[] tokenArray = new byte[4];
        new SecureRandom().nextBytes(tokenArray);
        int code = (ByteBuffer.wrap(tokenArray).getInt() & 0x7FFFFFFF) % 900000 + 100000;
        return String.valueOf(code);
    }
}

