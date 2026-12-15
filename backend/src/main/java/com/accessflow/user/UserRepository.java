package com.accessflow.user;

import com.accessflow.security.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByEmail(String email);

    @Query("""
            select u from User u
            where (:role is null or u.role = :role)
              and (:search is null
                   or lower(u.fullName) like lower(concat('%', cast(:search as string), '%'))
                   or u.email like lower(concat('%', cast(:search as string), '%'))
                   or lower(u.department) like lower(concat('%', cast(:search as string), '%')))
            """)
    Page<User> search(@Param("search") String search, @Param("role") Role role, Pageable pageable);
}
