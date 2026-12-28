package com.clinicpilot.staff;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Restricted to the current clinic by Hibernate and by row-level security. */
public interface StaffUserRepository extends JpaRepository<StaffUser, UUID> {

    List<StaffUser> findByRoleAndActiveTrueOrderByFullNameAsc(String role);

    Optional<StaffUser> findOneById(UUID id);
}
