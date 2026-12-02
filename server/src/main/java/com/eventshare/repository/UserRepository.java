package com.eventshare.repository;

import com.eventshare.model.Role;
import com.eventshare.model.User;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface UserRepository extends JpaRepository<User, UUID> {
    boolean existsByRole(Role role);
    boolean existsByEmailIgnoreCase(String email);
    Optional<User> findByEmail(String email);
    List<User> findAllByRoleOrderByEmailAsc(Role role);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findForUpdateByIdAndRole(UUID id, Role role);
}
