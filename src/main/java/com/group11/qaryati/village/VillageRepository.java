package com.group11.qaryati.village;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
<<<<<<< HEAD
import org.springframework.lang.Nullable;
=======
import com.group11.qaryati.village.spec.VillageSpecifications;
>>>>>>> refs/remotes/origin/main

/**
 * Repository for Village entities with Spring Data JPA Specification support
 * for dynamic, composable locality searches.
 */
public interface VillageRepository extends JpaRepository<Village, Long>, JpaSpecificationExecutor<Village> {

    @Override
    @EntityGraph(attributePaths = "locality")
    Optional<Village> findById(Long id);

    @EntityGraph(attributePaths = "locality")
    List<Village> findTop1000ByOrderByIdAsc();

    @Override
    @EntityGraph(attributePaths = "locality")
    Page<Village> findAll(@Nullable Specification<Village> spec, Pageable pageable);
}
