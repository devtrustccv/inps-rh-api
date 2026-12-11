package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.DeclaracaoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeclaracaoEntityRepository extends
    JpaRepository<DeclaracaoEntity, Long>,
    JpaSpecificationExecutor<DeclaracaoEntity> {

  default DeclaracaoEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "DeclaracaoEntity not found for id: " + id));
  }

  Optional<DeclaracaoEntity> findByUuid(UUID uuid);

  /** Próximo número "NN/DARH/ano" do ano: sequência própria das declarações, recomeça em 1 em cada ano. */
  @Query("select coalesce(max(d.numero), 0) + 1 from DeclaracaoEntity d where d.anoNumero = :ano")
  Integer proximoNumero(@Param("ano") Integer ano);
}
