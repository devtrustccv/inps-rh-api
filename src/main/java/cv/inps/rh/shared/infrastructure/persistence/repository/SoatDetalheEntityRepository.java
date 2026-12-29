package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.processamento.application.dto.SoatDetalheDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatDetalheEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SoatDetalheEntityRepository extends
    JpaRepository<SoatDetalheEntity, Long>,
    JpaSpecificationExecutor<SoatDetalheEntity> {

  default SoatDetalheEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "SoatDetalheEntity not found for id: " + id));
  }

  Optional<SoatDetalheEntity> findByUuid(String uuid);

  default SoatDetalheEntity findByUuidOrThrow(String uuid) {
    return findByUuid(uuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("SoatDetalheEntity not found for uuid: " + uuid));
  }

  /** A colocação e o documento vêm da RH_V_SOAT; o left join mantém quem não tem mobilidade ativa. */
  @Query(value = """
      SELECT NEW cv.inps.rh.processamento.application.dto.SoatDetalheDTO(
            s.uuid,
            so.uuid,
            f.uuid,
            r.id,
            coalesce(v.direcaoId, s.dirServId),
            s.nuTrabAuto,
            s.nuTrabMan,
            s.vlRemunAuto,
            s.vlRemunMan,
            s.obs,
            s.estado,
            f.nome,
            v.tpDocumento,
            v.numDocumento,
            v.nomeDirecao
      )
      FROM SoatDetalheEntity s
      JOIN s.soat so
      JOIN s.fun f
      LEFT JOIN s.prRem r
      LEFT JOIN SoatViewEntity v ON v.soatDetUuid = s.uuid
      WHERE so.uuid = :soatUuid
        AND (:direcaoId IS NULL OR coalesce(v.direcaoId, s.dirServId) = :direcaoId)
      ORDER BY f.nome, s.id
      """,
      countQuery = """
      SELECT count(s.id)
      FROM SoatDetalheEntity s
      LEFT JOIN SoatViewEntity v ON v.soatDetUuid = s.uuid
      WHERE s.soat.uuid = :soatUuid
        AND (:direcaoId IS NULL OR coalesce(v.direcaoId, s.dirServId) = :direcaoId)
      """)
  Page<SoatDetalheDTO> findAllBySoatId(
      @Param("soatUuid") String soatUuid,
      @Param("direcaoId") Long direcaoId,
      Pageable page
  );

  List<SoatDetalheEntity> findBySoat_Id(Long soatId);

  List<SoatDetalheEntity> findBySoat_IdInAndEstado(List<Long> soatIds, String estado);

  boolean existsBySoat_IdAndEstado(Long soatId, String estado);
}
