package com.marketscout.security;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BootstrapAdminTest {

    @Test
    @DisplayName("Creates initial workspace and ADMIN when users table is empty and credentials configured")
    void createsAdminWhenEmpty() {
        UserRepository userRepository = mock(UserRepository.class);
        WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.count()).thenReturn(0L);
        when(workspaceRepository.save(any(Workspace.class))).thenAnswer(invocation -> {
            Workspace ws = invocation.getArgument(0);
            ws.setId(UUID.randomUUID());
            return ws;
        });
        when(passwordEncoder.encode("SecretAdminPassword123!")).thenReturn("$argon2id$mockedhash");

        BootstrapAdmin bootstrapAdmin = new BootstrapAdmin(
                userRepository,
                workspaceRepository,
                passwordEncoder,
                "admin@marketscout.local",
                "SecretAdminPassword123!"
        );

        bootstrapAdmin.run(new DefaultApplicationArguments());

        verify(workspaceRepository).save(any(Workspace.class));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());

        User savedUser = userCaptor.getValue();
        assertThat(savedUser.getEmail()).isEqualTo("admin@marketscout.local");
        assertThat(savedUser.getPasswordHash()).isEqualTo("$argon2id$mockedhash");
        assertThat(savedUser.getRole()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("Does nothing when users table is not empty")
    void skipsWhenUsersTableNotEmpty() {
        UserRepository userRepository = mock(UserRepository.class);
        WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.count()).thenReturn(1L);

        BootstrapAdmin bootstrapAdmin = new BootstrapAdmin(
                userRepository,
                workspaceRepository,
                passwordEncoder,
                "admin@marketscout.local",
                "SecretAdminPassword123!"
        );

        bootstrapAdmin.run(new DefaultApplicationArguments());

        verify(workspaceRepository, never()).save(any(Workspace.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Does nothing when bootstrap credentials are blank")
    void skipsWhenCredentialsBlank() {
        UserRepository userRepository = mock(UserRepository.class);
        WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        when(userRepository.count()).thenReturn(0L);

        BootstrapAdmin bootstrapAdmin = new BootstrapAdmin(
                userRepository,
                workspaceRepository,
                passwordEncoder,
                "",
                ""
        );

        bootstrapAdmin.run(new DefaultApplicationArguments());

        verify(workspaceRepository, never()).save(any(Workspace.class));
        verify(userRepository, never()).save(any(User.class));
    }
}
