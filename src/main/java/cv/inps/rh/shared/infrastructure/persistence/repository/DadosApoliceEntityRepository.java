package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.processamento.application.dto.ApoliceResumoDTO;
import cv.inps.rh.processamento.application.dto.DadosApoliceResponseDTO;
import cv.inps.rh.shared.infrastructure.persistence.entity.DadosApoliceEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DadosApoliceEntityRepository extends JpaRepository<DadosApoliceEntity, Long>, JpaSpecificationExecutor<DadosApoliceEntity> {

  @Query("""
      SELECT NEW cv.inps.rh.processamento.application.dto.DadosApoliceResponseDTO(
        d.id,
        d.dadosInstituicao.uuid,
        d.numApolice,
        d.ilhaId,
        d.dataApolice,
        d.estado
      )
      FROM DadosApoliceEntity d
      WHERE d.estado = :estado
      """
  )
  Page<DadosApoliceResponseDTO> findAllByEstado(
      @Param("estado") String estado,
      Pageable page
  );

  List<DadosApoliceEntity> findByEstadoOrderByNumApoliceAscIlhaIdAsc(String estado);

  List<DadosApoliceEntity> findByNumApoliceAndEstado(String numApolice, String estado);

  @Query(value = """
      SELECT NEW cv.inps.rh.processamento.application.dto.ApoliceResumoDTO(
        min(d.id), d.numApolice, min(d.dataApolice))
      FROM DadosApoliceEntity d
      WHERE d.estado = 'A'
      GROUP BY d.numApolice
      ORDER BY d.numApolice
      """,
      countQuery = "SELECT count(distinct d.numApolice) FROM DadosApoliceEntity d WHERE d.estado = 'A'")
  Page<ApoliceResumoDTO> findApolicesAtivas(Pageable page);
}
