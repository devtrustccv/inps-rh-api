package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.EquipamentoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EquipamentoEntityRepository extends
    JpaRepository<EquipamentoEntity, Long>,
    JpaSpecificationExecutor<EquipamentoEntity> {

  default EquipamentoEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "EquipamentoEntity not found for id: " + id));
  }

  List<EquipamentoEntity> findAllByIdUps_idAndEstado(Long upsId, Estado estado);

  Optional<EquipamentoEntity> findByUuid(UUID uuid);

  /** Há outro equipamento com o mesmo id (o ID_EQUIPAMENTO é único na BD), além do registo {@code uuid}. */
  @Query("""
      select count(e) > 0 from EquipamentoEntity e
      where upper(trim(e.idEquipamento)) = :idEquipamento and (:uuid is null or e.uuid <> :uuid)""")
  boolean existsIdEquipamentoDuplicado(@Param("idEquipamento") String idEquipamento, @Param("uuid") UUID uuid);

  default EquipamentoEntity findByUuidOrThrow(UUID uuid) {
    return findByUuid(uuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("EquipamentoEntity not found for id: " + uuid));
  }

}
