package dev.dp.platform.identity;

import dev.dp.platform.billing.BandwidthService;
import dev.dp.platform.billing.PlanResolver;
import dev.dp.platform.common.ApiException;
import dev.dp.platform.common.Passwords;
import dev.dp.platform.projects.ProjectRepo;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceEmailTest {

    @Test
    void verifiesTokenOnceAndMarksUserVerified() {
        UUID userId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        String raw = "ev_test_token";
        AuthRepo repo = mock(AuthRepo.class);
        User user = new User(userId, "user@example.com", "User", Instant.now(), Instant.now());
        when(repo.verificationByHash(Passwords.sha256(raw)))
                .thenReturn(Optional.of(new AuthRepo.VerificationRow(tokenId, userId,
                        Instant.now().plusSeconds(600), null)));
        when(repo.findUser(userId)).thenReturn(Optional.of(user));

        AuthService auth = new AuthService(repo, mock(ProjectRepo.class), mock(PlanResolver.class),
                mock(BandwidthService.class));
        assertThat(auth.verifyEmail(raw).emailVerifiedAt()).isNotNull();

        verify(repo).markEmailVerified(userId);
        verify(repo).markVerificationUsed(tokenId);
        verify(repo).deleteVerificationsForUser(userId);
    }

    @Test
    void rejectsExpiredOrUsedToken() {
        AuthRepo repo = mock(AuthRepo.class);
        User user = new User(UUID.randomUUID(), "user@example.com", "User", Instant.now(), null);
        when(repo.verificationByHash(Passwords.sha256("expired")))
                .thenReturn(Optional.of(new AuthRepo.VerificationRow(UUID.randomUUID(), user.id(),
                        Instant.now().minusSeconds(1), null)));
        AuthService auth = new AuthService(repo, mock(ProjectRepo.class), mock(PlanResolver.class),
                mock(BandwidthService.class));

        assertThatThrownBy(() -> auth.verifyEmail("expired"))
                .isInstanceOf(ApiException.class);
    }
}
