package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.processamento.application.dto.BaixaMedicaDetailDTO;
import cv.inps.rh.processamento.application.dto.BaixaMedicaRowDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.AbonosBeneficiosEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;


@Repository
public interface AbonosBeneficiosEntityRepository extends
    JpaRepository<AbonosBeneficiosEntity, Long>,
    JpaSpecificationExecutor<AbonosBeneficiosEntity> {

  default AbonosBeneficiosEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "AbonosBeneficiosEntity not found for id: " + id));
  }

  Optional<AbonosBeneficiosEntity> findByUuid(UUID uuid);

  @Query("""
      SELECT new cv.inps.rh.processamento.application.dto.BaixaMedicaRowDTO(
          null,
          t.estado,
          COALESCE(dir.siga, dir.nome),
          sec.nome,
          f.nome,
          vin.nome,
          cg.nome,
          ps.nome,
          psd.motivo,
          t.dataInicio,
          t.dataFim,
          t.uuid
      )
      FROM AbonosBeneficiosEntity t, TiposRelacionamentoEntity tr
      LEFT JOIN t.funId f
      LEFT JOIN t.paramSitId ps
      LEFT JOIN t.paramSitDetId psd
      LEFT JOIN tr.mobId mob
      LEFT JOIN mob.instidId dir
      LEFT JOIN mob.secaoId sec
      LEFT JOIN tr.contrVinculoId cv
      LEFT JOIN cv.vinculoId vin
      LEFT JOIN tr.cargoId cg
      WHERE tr.funId.id = f.id AND tr.estActAdm = 1
          AND t.estado <> cv.inps.rh.shared.application.constants.Estado.E
          AND (:nomefuncionario IS NULL OR LOWER(f.nome) LIKE LOWER(CONCAT('%', :nomefuncionario, '%')))
          AND (:startDate IS NULL OR t.dataInicio = :startDate)
          AND (:endDate IS NULL OR t.dataFim = :endDate)
          AND (:direcaoId IS NULL OR dir.id = :direcaoId)
          AND (:tipoAbonoId IS NULL OR ps.id = :tipoAbonoId)
          AND (:abonoUuid IS NULL OR t.uuid = :abonoUuid)
      """)
  Page<BaixaMedicaRowDTO> getListaBaixamedica(
      @Param("nomefuncionario") String nomefuncionario,
      @Param("direcaoId") Long direcaoId,
      @Param("startDate") LocalDate startDate,
      @Param("endDate") LocalDate endDate,
      @Param("tipoAbonoId") Long tipoAbonoId,
      @Param("abonoUuid") UUID abonoUuid,
      Pageable pageable
  );

  @Query("""
      SELECT new cv.inps.rh.processamento.application.dto.BaixaMedicaDetailDTO(
          null,
          t.estado,
          dir.nome,
          sec.nome,
          f.nome,
          f.uuid,
          vin.nome,
          cg.nome,
          ps.id,
          ps.nome,
          psd.id,
          psd.motivo,
          t.dataInicio,
          t.dataFim,
          t.uuid,
          null,
          tr.id,
          ps.id,
          null
      )
      FROM AbonosBeneficiosEntity t, TiposRelacionamentoEntity tr
      LEFT JOIN t.funId f
      LEFT JOIN t.paramSitId ps
      LEFT JOIN t.paramSitDetId psd
      LEFT JOIN tr.mobId mob
      LEFT JOIN mob.instidId dir
      LEFT JOIN mob.secaoId sec
      LEFT JOIN tr.contrVinculoId cv
      LEFT JOIN cv.vinculoId vin
      LEFT JOIN tr.cargoId cg
      WHERE tr.funId.id = f.id AND tr.estActAdm = 1 AND t.uuid = :abonoUuid
      """)
  Optional<BaixaMedicaDetailDTO> getBaixaMedica(@Param("abonoUuid") UUID abonoUuid);

  default AbonosBeneficiosEntity findByUuidOrThrow(UUID uuid) {
    return findByUuid(uuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("AbonosBeneficiosEntity not found for uuid: " + uuid));
  }

}
