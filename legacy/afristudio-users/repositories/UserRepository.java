package tz.com.microfinace.auth.users.repositories;

import afriUtils.enums.UserType;
import afristudio.users.entities.Role;
import afristudio.users.entities.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailAndType(String userName, UserType type);

    List<User> findUserByRoles(Role role);

    List<User> findAllByType(UserType type);

    Optional<User> findByActivationToken(String token);

    Optional<User> findByEmail(String email);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);

    Optional<User> findByEmailAndActivationCode(String email, String code);
}
