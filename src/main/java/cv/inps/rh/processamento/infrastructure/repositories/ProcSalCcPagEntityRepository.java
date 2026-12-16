package cv.inps.rh.processamento.infrastructure.repositories;

import cv.inps.rh.processamento.application.dto.DetalhesProcessamentoRowDTO;
import cv.inps.rh.processamento.application.dto.ResumoProcPagamentoDTO;
import cv.inps.rh.processamento.infrastructure.persistence.entity.ProcSalCcPagEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;


@Repository
public interface ProcSalCcPagEntityRepository extends
    JpaRepository<ProcSalCcPagEntity, Long>,
    JpaSpecificationExecutor<ProcSalCcPagEntity> {

  @Query("""
          SELECT new cv.inps.rh.processamento.application.dto.ResumoProcPagamentoDTO(
              e.itemActo,
              e.descricao,
              e.shortDesc,
              e.tipo,
              e.procSalId,
              COUNT(DISTINCT e.tiprelId),
              sum(e.valor),
              null,
              null
          )
          FROM ProcSalCcPagEntity e
          WHERE e.procSalId IN (:procId)
          GROUP BY e.itemActo,e.descricao, e.shortDesc, e.tipo, e.procSalId
      """)
  List<ResumoProcPagamentoDTO> getPagamentosForOne(@Param("procId") Long procId);

  @Query("""
          SELECT new cv.inps.rh.processamento.application.dto.ResumoProcPagamentoDTO(
              e.itemActo,
              e.descricao,
              e.shortDesc,
              e.tipo,
              null,
              COUNT(DISTINCT e.tiprelId),
              sum(e.valor),
              null,
              null
          )
          FROM ProcSalCcPagEntity e
          WHERE e.procSalId IN (:procId)
          GROUP BY e.itemActo,e.descricao, e.shortDesc, e.tipo
      """)
  List<ResumoProcPagamentoDTO> getPagamentos(@Param("procId") List<Long> procId);


  @Query("""
          SELECT new cv.inps.rh.processamento.application.dto.DetalhesProcessamentoRowDTO(
              e.nome,
              e.cargo,
              e.relacao,
              e.valor,
              e.descricao,
              e.shortDesc,
              null
          )
          FROM ProcSalCcPagEntity e
          WHERE e.tipo = :tipoMovimento
                AND e.procSalId = :procId
                AND (:shortDesc IS NULL OR e.shortDesc = :shortDesc)
                AND (:idItemAto IS NULL OR e.itemActo = :idItemAto)
      """)
  List<DetalhesProcessamentoRowDTO> getDetalhesPagamento(
      @Param("tipoMovimento") String tipoMovimento,
      @Param("procId") Long procSalId,
      @Param("idItemAto") Long idItemAto,
      @Param("shortDesc") String shortDesc
  );

  List<ProcSalCcPagEntity> findByProcSalId(Long procFuncId);

  List<ProcSalCcPagEntity> findByProcSalIdAndFunId(Long procFuncId, Long funId);

}
