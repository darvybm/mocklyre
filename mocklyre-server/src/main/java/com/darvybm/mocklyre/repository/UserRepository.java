package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

  Optional<User> findByUsername(String username);

  boolean existsByUsername(String username);

  boolean existsByEmail(String email);

  boolean existsByEmailAndIdNot(String email, UUID id);

  boolean existsByRole(UserRole role);

  long countByRoleAndEnabledTrue(UserRole role);

  /**
   * Waits for whoever else is naming one of the user's projects, and keeps the turn until the
   * transaction ends: between looking for a name and using it, nobody else takes it.
   */
  @Query(value = "SELECT id FROM users WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
  Optional<UUID> holdProjectNames(@Param("id") UUID id);

  /** Case-insensitive search on name, username and email. */
  @Query(
      """
      select u from User u
      where lower(u.name) like lower(concat('%', :query, '%'))
         or u.username like lower(concat('%', :query, '%'))
         or u.email like lower(concat('%', :query, '%'))
      """)
  Page<User> search(@Param("query") String query, Pageable pageable);
}
