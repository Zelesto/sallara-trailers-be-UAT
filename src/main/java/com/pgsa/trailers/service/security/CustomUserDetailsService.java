package com.pgsa.trailers.service.security;

import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.repository.AppUserRepository;
import com.pgsa.trailers.repository.DriverRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Collectors;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final AppUserRepository userRepository;
    private final DriverRepository driverRepository;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String loginIdentifier) throws UsernameNotFoundException {
        String identifier = loginIdentifier == null ? "" : loginIdentifier.trim();
        log.debug("Loading account for authentication");

        Optional<AppUser> account = userRepository.findByEmailIgnoreCase(identifier)
                .or(() -> userRepository.findByUsernameIgnoreCase(identifier))
                ;
        AppUser appUser = account.orElseGet(() -> findDriverAccount(identifier).orElseThrow(() -> {
                    log.warn("No account found for authentication identifier");
                    return new UsernameNotFoundException("Account not found");
                }));

        log.debug("Account details loaded, enabled: {}", appUser.isEnabled());

        // Force initialization of roles within transaction
        var authorities = appUser.getRoles().stream()
                .map(role -> {
                    // Force initialization of permissions if needed
                    role.getPermissions().size(); // This triggers lazy loading
                    return new SimpleGrantedAuthority("ROLE_" + role.getName());
                })
                .collect(Collectors.toList());

        log.debug("User authorities: {}", authorities);

        return User.builder()
                .username(appUser.getEmail())
                .password(appUser.getPasswordHash())
                .authorities(authorities)
                .disabled(!appUser.isEnabled())
                .build();
    }

    private Optional<AppUser> findDriverAccount(String identifier) {
        if (identifier.isBlank() || identifier.contains("@")) {
            return Optional.empty();
        }

        Map<Long, AppUser> matches = new LinkedHashMap<>();
        List<String> phoneDigits = phoneNumberCandidates(identifier);
        if (!phoneDigits.isEmpty()) {
            addDriverAccounts(matches, driverRepository.findByPhoneNumberDigitsIn(phoneDigits));
        }

        String nationalIdNumber = identifier.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
        if (!nationalIdNumber.isBlank()) {
            driverRepository.findByNationalIdNumberIgnoreCase(nationalIdNumber)
                    .map(Driver::getAppUser)
                    .filter(java.util.Objects::nonNull)
                    .ifPresent(user -> matches.put(user.getId(), user));
        }

        return matches.size() == 1 ? Optional.of(matches.values().iterator().next()) : Optional.empty();
    }

    private List<String> phoneNumberCandidates(String identifier) {
        if (!identifier.matches("[+()\\d\\s.-]+")) {
            return List.of();
        }
        String digits = identifier.replaceAll("\\D", "");
        if (digits.length() < 7) {
            return List.of();
        }

        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(digits);
        if (digits.startsWith("27") && digits.length() == 11) {
            candidates.add("0" + digits.substring(2));
        } else if (digits.startsWith("0") && digits.length() == 10) {
            candidates.add("27" + digits.substring(1));
        }
        return new ArrayList<>(candidates);
    }

    private void addDriverAccounts(Map<Long, AppUser> matches, List<Driver> drivers) {
        drivers.stream()
                .map(Driver::getAppUser)
                .filter(java.util.Objects::nonNull)
                .forEach(user -> matches.put(user.getId(), user));
    }
}