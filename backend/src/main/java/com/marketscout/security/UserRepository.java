package com.marketscout.security;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<User> findAllByWorkspaceId(UUID workspaceId);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByEmailIgnoreCaseAndWorkspaceId(String email, UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
    long countByWorkspaceIdAndRole(UUID workspaceId, String role);
}
