package com.ai.ecommerce.authservice.service;

import com.ai.ecommerce.authservice.config.EmfMetrics;
import com.ai.ecommerce.authservice.dto.AuthResponse;
import com.ai.ecommerce.authservice.dto.LoginRequest;
import com.ai.ecommerce.authservice.dto.RegisterRequest;
import com.ai.ecommerce.authservice.entity.User;
import com.ai.ecommerce.authservice.entity.Role;
import com.ai.ecommerce.authservice.entity.RefreshToken;
import com.ai.ecommerce.authservice.repository.UserRepository;
import com.ai.ecommerce.authservice.security.JwtUtil;
import com.amazonaws.xray.AWSXRay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

import static net.logstash.logback.argument.StructuredArguments.kv;

@Service
public class AuthService {

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenService refreshTokenService;
    private final EmfMetrics metrics;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                       AuthenticationManager authenticationManager, RefreshTokenService refreshTokenService,
                       EmfMetrics metrics) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.authenticationManager = authenticationManager;
        this.refreshTokenService = refreshTokenService;
        this.metrics = metrics;
    }

    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            return new AuthResponse("Email Already Exists!");
        }

        User user = new User(
                request.getName(),
                request.getEmail(),
                passwordEncoder.encode(request.getPassword()),
                Role.USER // default role
        );

        userRepository.save(user);

        return new AuthResponse("Registered User Successfully");
    }

    public AuthResponse login(LoginRequest request) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            request.getEmail(),
                            request.getPassword()
                    )
            );

            User user = userRepository.findByEmail(request.getEmail()).orElseThrow(
                    () -> new RuntimeException("User not found")
            );

            String token = jwtUtil.generateToken(user);

            // Create refresh token
            RefreshToken refreshToken = refreshTokenService.createRefreshToken(user);

            // Observabilité : succès
            annotateLoginResult("SUCCESS");
            metrics.count("LoginSuccess");
            logger.info("Login succeeded {}", kv("userId", user.getId()));

            return new AuthResponse("Login Successful", token, refreshToken.getToken());

        } catch (AuthenticationException e) {
            // Observabilité : échec. La réponse HTTP reste 200 (contrat d'origine),
            // donc seule cette métrique métier rend les échecs visibles.
            String reason = loginFailureReason(e);
            annotateLoginResult("FAILED");
            metrics.count("LoginFailed", "Reason", reason);
            // On ne logge PAS l'email (donnée personnelle) : la raison suffit
            logger.warn("Login failed {}", kv("reason", reason));

            return new AuthResponse("Invalid email or password");
        }
    }

    public AuthResponse refreshToken(String refreshTokenStr) {
        RefreshToken refreshToken = refreshTokenService.findByToken(refreshTokenStr)
                .orElseThrow(() -> new RuntimeException("Refresh token not found"));

        refreshTokenService.verifyExpiration(refreshToken);

        User user = refreshToken.getUser();
        String token = jwtUtil.generateToken(user);

        return new AuthResponse("Token Refreshed Successfully", token, refreshTokenStr);
    }

    public User getUserByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));
    }

    // Valeurs COURTES et STABLES -> utilisables comme dimension Reason
    private static String loginFailureReason(AuthenticationException e) {
        if (e instanceof BadCredentialsException) return "BAD_CREDENTIALS";
        if (e instanceof DisabledException) return "ACCOUNT_DISABLED";
        if (e instanceof LockedException) return "ACCOUNT_LOCKED";
        return "OTHER";
    }

    private static void annotateLoginResult(String result) {
        AWSXRay.getCurrentSegmentOptional()
                .ifPresent(segment -> segment.putAnnotation("loginResult", result));
    }
}