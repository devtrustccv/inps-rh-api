package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamVinculoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;


@Repository
public interface ParamVinculoEntityRepository extends
    JpaRepository<ParamVinculoEntity, Long>,
    JpaSpecificationExecutor<ParamVinculoEntity> {

  Optional<ParamVinculoEntity> findByUuid(UUID uuid);

  default ParamVinculoEntity findByUuidOrThrow(UUID uuid) {
    return this.findByUuid(uuid)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "ParamVinculoEntity not found for id: " + uuid));
  }

  List<ParamVinculoEntity> findAllByEstado(Estado estado);

  /** Há outro vínculo não eliminado com este código (comparação sem maiúsculas/espaços)? */
  @Query("""
      select count(e) > 0 from ParamVinculoEntity e
      where upper(trim(e.codigo)) = :codigo and e.estado <> :eliminado and (:id is null or e.id <> :id)""")
  boolean existsCodigoDuplicado(@Param("codigo") String codigo, @Param("id") Long id, @Param("eliminado") Estado eliminado);

  List<ParamVinculoEntity> findAllByEstadoAndParamContratoId_Id(Estado estado, Long paramContratoIdId);

}
