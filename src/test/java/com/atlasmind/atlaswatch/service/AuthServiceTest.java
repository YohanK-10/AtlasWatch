package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.dto.LoginUserDto;
import com.atlasmind.atlaswatch.dto.PasswordResetConfirmDto;
import com.atlasmind.atlaswatch.dto.RegisterUserDto;
import com.atlasmind.atlaswatch.dto.VerifyUserDto;
import com.atlasmind.atlaswatch.exceptions.ServiceUnavailableException;
import com.atlasmind.atlaswatch.exceptions.TooManyAttemptsException;
import com.atlasmind.atlaswatch.exceptions.TooManyCodeAttemptsException;
import org.springframework.mail.MailSendException;
import org.springframework.security.authentication.BadCredentialsException;
import com.atlasmind.atlaswatch.exceptions.VerificationException;
import com.atlasmind.atlaswatch.exceptions.WeakPasswordException;
import com.atlasmind.atlaswatch.models.User;
import com.atlasmind.atlaswatch.repository.UserRepository;
import com.atlasmind.atlaswatch.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String HOME = "203.0.113.7";

    @Mock
    private UserRepository userRepository;
    @Mock
    private EmailService emailService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private PasswordChangeService passwordChangeService;
    @Mock
    private AttemptLimiter attemptLimiter;

    @InjectMocks
    private AuthService authService;

    @Test
    void signUpCreatesDisabledUserAndSendsVerificationEmail() throws Exception {
        RegisterUserDto dto = new RegisterUserDto("user@example.com", "StrongPass1!", "alice");
        when(userRepository.findByEmail(dto.getEmail())).thenReturn(Optional.empty());
        when(userRepository.findByUsername(dto.getUsername())).thenReturn(Optional.empty());
        when(passwordEncoder.encode(dto.getPassword())).thenReturn("encoded-password");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User result = authService.signUp(dto, HOME);

        assertEquals("alice", result.getUsername());
        assertEquals("user@example.com", result.getEmail());
        assertFalse(result.isEnabled());
        assertNotNull(result.getVerificationCode());
        assertNotNull(result.getExpirationTimeOfVerificationCode());
        verify(emailService).sendVerificationEmail(eq("user@example.com"), anyString(), contains(result.getVerificationCode()));
        verify(userRepository).save(result);
    }

    @Test
    void signUpRejectsWeakPassword() {
        RegisterUserDto dto = new RegisterUserDto("user@example.com", "weak", "alice");

        assertThrows(WeakPasswordException.class, () -> authService.signUp(dto, HOME));
        verifyNoInteractions(userRepository, emailService, passwordEncoder);
    }

    @Test
    void authenticateRejectsUnverifiedUser() {
        User disabledUser = TestFixtures.user(1L, "alice", "user@example.com");
        disabledUser.setEnable(false);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(disabledUser));

        assertThrows(DisabledException.class,
                () -> authService.authenticate(new LoginUserDto("alice", "StrongPass1!"), HOME));

        verify(authenticationManager, never()).authenticate(any());
    }

    @Test
    void requestPasswordResetStoresCodeAndEmailsUser() throws Exception {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));

        authService.requestPasswordReset("user@example.com", HOME);

        assertNotNull(user.getPasswordResetCode());
        assertNotNull(user.getExpirationTimeOfPasswordResetCode());
        verify(emailService).sendVerificationEmail(eq("user@example.com"), anyString(), contains(user.getPasswordResetCode()));
        verify(userRepository).save(user);
    }

    @Test
    void resetPasswordRejectsWrongCode() {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        user.setPasswordResetCode("123456");
        user.setExpirationTimeOfPasswordResetCode(java.time.LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(userRepository.claimCodeAttempt(eq(1L), anyInt(), any(), any())).thenReturn(1);

        assertThrows(VerificationException.class, () -> authService.resetPassword(
                new PasswordResetConfirmDto("user@example.com", "999999", "StrongPass1!")));
        verify(userRepository, never()).resetCodeAttempts(any());
    }

    @Test
    void resetPasswordRefusesEvenTheCorrectCodeOnceGuessesAreUsedUp() {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        user.setPasswordResetCode("123456");
        user.setExpirationTimeOfPasswordResetCode(java.time.LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(userRepository.claimCodeAttempt(eq(1L), anyInt(), any(), any())).thenReturn(0);

        assertThrows(TooManyCodeAttemptsException.class, () -> authService.resetPassword(
                new PasswordResetConfirmDto("user@example.com", "123456", "StrongPass1!")));
        verify(userRepository, never()).save(any());
    }

    @Test
    void verifyUserRefusesEvenTheCorrectCodeOnceGuessesAreUsedUp() {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        user.setEnable(false);
        user.setVerificationCode("123456");
        user.setExpirationTimeOfVerificationCode(java.time.LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(userRepository.claimCodeAttempt(eq(1L), anyInt(), any(), any())).thenReturn(0);

        assertThrows(TooManyCodeAttemptsException.class, () -> authService.verifyUser(
                new VerifyUserDto("user@example.com", null, "123456")));
        assertFalse(user.isEnabled());
    }

    @Test
    void everyLoginIsCountedBeforeThePasswordIsChecked() {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        doThrow(new TooManyAttemptsException("wait")).when(attemptLimiter).claimLogin("id-1", HOME);

        assertThrows(TooManyAttemptsException.class,
                () -> authService.authenticate(new LoginUserDto("alice", "StrongPass1!"), HOME));
        verifyNoInteractions(authenticationManager);
    }

    @Test
    void wrongPasswordDoesNotGiveTheAttemptBack() {
        User user = TestFixtures.user(1L, "alice", "user@example.com");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("no"));

        assertThrows(BadCredentialsException.class,
                () -> authService.authenticate(new LoginUserDto("alice", "wrong"), HOME));
        verify(attemptLimiter, never()).loginSucceeded(anyString(), anyString());
    }

    @Test
    void failedEmailIsReportedAndLeavesNoHalfMadeAccount() throws Exception {
        RegisterUserDto dto = new RegisterUserDto("user@example.com", "StrongPass1!", "alice");
        doThrow(new MailSendException("down")).when(emailService).sendVerificationEmail(anyString(), anyString(), anyString());

        assertThrows(ServiceUnavailableException.class, () -> authService.signUp(dto, HOME));
        verify(userRepository, never()).save(any());
        verify(attemptLimiter).emailFailed("user@example.com", HOME);
    }

    @Test
    void registeringAgainBeforeVerifyingUsesTheNewPassword() {
        User waiting = TestFixtures.user(1L, "alice", "user@example.com");
        waiting.setEnable(false);
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(waiting));
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(waiting));
        when(passwordEncoder.encode("SecondPass2!")).thenReturn("second-encoded");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User result = authService.signUp(new RegisterUserDto("user@example.com", "SecondPass2!", "alice"), HOME);

        assertEquals("second-encoded", result.getPassword());
    }

    @Test
    void verifyingTwiceExplainsThatTheAccountIsReady() {
        User verified = TestFixtures.user(1L, "alice", "user@example.com");
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(verified));

        VerificationException error = assertThrows(VerificationException.class, () -> authService.verifyUser(
                new VerifyUserDto("user@example.com", null, "123456")));
        assertTrue(error.getMessage().contains("already verified"));
    }
}
