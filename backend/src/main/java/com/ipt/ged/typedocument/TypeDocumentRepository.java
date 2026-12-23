package com.ipt.ged.typedocument;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TypeDocumentRepository extends JpaRepository<TypeDocument, UUID> {

    /**
     * Type verrouillé, pour une modification complète. Seules les colonnes
     * modifiées étant écrites, deux modifications simultanées se mélangeraient :
     * le point de départ de l'une avec le plan d'indexation de l'autre. Le verrou
     * les fait se suivre, sans bloquer les dépôts.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TypeDocument t where t.id = :id")
    Optional<TypeDocument> findByIdPourEcriture(@Param("id") UUID id);

    /* Le tri n'est plus figé dans le nom des méthodes : un « OrderByIdDesc »
       l'emporte sur le Sort du Pageable, ce qui rendait les en-têtes de colonne
       cliquables sans effet. */

    Page<TypeDocument> findBySupprimeFalseAndTypeDeDocumentContainingIgnoreCase(String search, Pageable pageable);

    Page<TypeDocument> findBySupprimeTrueAndTypeDeDocumentContainingIgnoreCase(String search, Pageable pageable);

    List<TypeDocument> findByIdInAndSupprimeFalse(List<UUID> ids);

    List<TypeDocument> findByIdInAndSupprimeTrue(List<UUID> ids);

    List<TypeDocument> findBySupprimeFalseOrderByIdAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);
}
