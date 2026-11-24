package com.group11.qaryati.village;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.lang.Nullable;
import com.group11.qaryati.village.spec.VillageSpecifications;

/**
 * Repository for Village entities with Spring Data JPA Specification support
 * for dynamic, composable locality searches.
 *
 * @author AliFoq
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

    /**
     * Backward-compatible delegation method to Specification-based queries.
     * @deprecated Use {@link #findAll(Specification, Pageable)} with {@link VillageSpecifications}.
     */
    @Deprecated
    default Page<Village> searchVillages(
            String name,
            String pattern,
            String governorate,
            String localityType,
            String historicalStatus,
            String historicalDistrict,
            Pageable pageable) {
        return findAll(
                Specification.allOf(
                        VillageSpecifications.withNormalizedName(name, "CONTAINS"),
                        VillageSpecifications.withGovernorate(governorate),
                        VillageSpecifications.withHistoricalDistrict(historicalDistrict),
                        VillageSpecifications.withLocalityType(localityType),
                        VillageSpecifications.withHistoricalStatus(historicalStatus)
                ),
                pageable
        );
    }

    /**
     * Backward-compatible delegation method to Specification-based queries.
     * @deprecated Use {@link #findAll(Specification, Pageable)} with {@link VillageSpecifications}.
     */
    @Deprecated
    default Page<Village> searchAnchoredVillages(
            String pattern,
            String governorate,
            String localityType,
            String historicalStatus,
            String historicalDistrict,
            Pageable pageable) {
        return findAll(
                Specification.allOf(
                        VillageSpecifications.withNormalizedName(pattern, "EXACT"),
                        VillageSpecifications.withGovernorate(governorate),
                        VillageSpecifications.withHistoricalDistrict(historicalDistrict),
                        VillageSpecifications.withLocalityType(localityType),
                        VillageSpecifications.withHistoricalStatus(historicalStatus)
                ),
                pageable
        );
    }
}
