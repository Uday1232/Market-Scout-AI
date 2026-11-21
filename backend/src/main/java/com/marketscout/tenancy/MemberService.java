package com.marketscout.tenancy;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.ResourceNotFoundException;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.SessionService;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.security.WorkspaceWriteGuard;
import com.marketscout.tenancy.dto.CreateMemberRequest;
import com.marketscout.tenancy.dto.CreateMemberResponse;
import com.marketscout.tenancy.dto.MemberResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MemberService {

    private final UserRepository userRepository;
    private final SessionService sessionService;
    private final PasswordEncoder passwordEncoder;
    private final WorkspaceWriteGuard workspaceWriteGuard;
    private final AuditLogger auditLogger;
    private final SecureRandom secureRandom = new SecureRandom();

    public MemberService(UserRepository userRepository,
                         SessionService sessionService,
                         PasswordEncoder passwordEncoder,
                         WorkspaceWriteGuard workspaceWriteGuard,
                         AuditLogger auditLogger) {
        this.userRepository = userRepository;
        this.sessionService = sessionService;
        this.passwordEncoder = passwordEncoder;
        this.workspaceWriteGuard = workspaceWriteGuard;
        this.auditLogger = auditLogger;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> listMembers(AuthenticatedUser user) {
        if (user == null || !"ADMIN".equalsIgnoreCase(user.role())) {
            throw new AccessDeniedException("Admin access required.");
        }

        return userRepository.findAllByWorkspaceId(user.workspaceId()).stream()
                .map(u -> new MemberResponse(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.getCreatedAt()))
                .toList();
    }

    @Transactional
    public CreateMemberResponse createMember(AuthenticatedUser user, CreateMemberRequest request, String ip) {
        if (user == null || !"ADMIN".equalsIgnoreCase(user.role())) {
            throw new AccessDeniedException("Admin access required.");
        }
        workspaceWriteGuard.assertCanWrite(user);

        String email = request.email() != null ? request.email().trim() : "";
        if (email.isBlank()) {
            throw new IllegalArgumentException("Email is required.");
        }

        if (userRepository.findByEmailIgnoreCase(email).isPresent()) {
            throw new IllegalArgumentException("Email is already registered.");
        }

        byte[] randomBytes = new byte[16];
        secureRandom.nextBytes(randomBytes);
        String oneTimePassword = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        User member = new User();
        member.setWorkspaceId(user.workspaceId());
        member.setEmail(email);
        member.setFullName(request.fullName() != null && !request.fullName().isBlank() ? request.fullName().trim() : "Member");
        member.setPasswordHash(passwordEncoder.encode(oneTimePassword));
        member.setRole("VIEWER");

        User saved = userRepository.save(member);
        auditLogger.log(user.workspaceId(), user.userId(), "MEMBER_CREATE", "USER", saved.getId().toString(), ip,
                Map.of("email", saved.getEmail(), "role", saved.getRole()));

        return new CreateMemberResponse(saved.getId(), saved.getEmail(), saved.getFullName(), saved.getRole(), oneTimePassword);
    }

    @Transactional
    public void deleteMember(AuthenticatedUser user, UUID memberId, String ip) {
        if (user == null || !"ADMIN".equalsIgnoreCase(user.role())) {
            throw new AccessDeniedException("Admin access required.");
        }
        workspaceWriteGuard.assertCanWrite(user);

        if (memberId.equals(user.userId())) {
            throw new CannotDeleteSelfException("Cannot delete your own account.");
        }

        User target = userRepository.findByIdAndWorkspaceId(memberId, user.workspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Member not found in workspace."));

        if ("ADMIN".equalsIgnoreCase(target.getRole())) {
            long adminCount = userRepository.countByWorkspaceIdAndRole(user.workspaceId(), "ADMIN");
            if (adminCount <= 1) {
                throw new CannotDeleteLastAdminException("Cannot delete the last admin in the workspace.");
            }
        }

        sessionService.revokeAllForUser(memberId);
        userRepository.deleteByIdAndWorkspaceId(memberId, user.workspaceId());

        auditLogger.log(user.workspaceId(), user.userId(), "MEMBER_DELETE", "USER", memberId.toString(), ip, Map.of());
    }
}
