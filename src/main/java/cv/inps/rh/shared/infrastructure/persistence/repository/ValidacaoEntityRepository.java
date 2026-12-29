package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;


@Repository
public interface ValidacaoEntityRepository extends JpaRepository<ValidacaoEntity, Long>, JpaSpecificationExecutor<ValidacaoEntity> {

  default ValidacaoEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "ValidacaoEntity not found for id: " + id));
  }

  Optional<ValidacaoEntity> findByUuid(UUID uuid);

  /** Validação de um registo identificado só pelo REFERENCIA_ID (ex.: CODIGO do ficheiro de movimentos). */
  Optional<ValidacaoEntity> findFirstByReferenciaNameAndReferenciaIdAndEstado(String referenciaName, Long referenciaId, Estado estado);

  default ValidacaoEntity findByUuidOrThrow(UUID uuid) {
    return this.findByUuid(uuid).orElseThrow(() -> IgrpResponseStatusException.notFound("ValidacaoEntity not found for id: " + uuid));
  }

  boolean existsByFunId_UuidAndEstadoAndTipoAccaoAndReferenciaName(UUID funIdUuid, Estado estado, String tipoAccao, String referenciaName);

  Optional<ValidacaoEntity> findByFunId_UuidAndEstadoAndTipoAccaoAndReferenciaName(UUID funIdUuid, Estado estado, String tipoAccao, String referenciaName);

  /** A mais recente da referência num estado (pode haver várias rejeitadas em I, como histórico). */
  Optional<ValidacaoEntity> findFirstByFunId_UuidAndEstadoAndTipoAccaoAndReferenciaNameOrderByIdDesc(UUID funIdUuid, Estado estado, String tipoAccao, String referenciaName);

  Optional<ValidacaoEntity> findByReferenciaUuidAndEstadoAndTipoAccaoAndReferenciaName(UUID referenciaUuid, Estado estado, String tipoAccao, String referenciaName);

  /**
   * Nº de validações de uma referência (ex.: renovações de um contrato) num dado estado/ação.
   */
  long countByReferenciaIdAndReferenciaNameAndTipoAccaoAndEstado(Long referenciaId, String referenciaName, String tipoAccao, Estado estado);

  /** Como acima, mas pela referência UUID (ex.: renovações de um contrato = contrato.uuid). */
  long countByReferenciaUuidAndReferenciaNameAndTipoAccaoAndEstado(java.util.UUID referenciaUuid, String referenciaName, String tipoAccao, Estado estado);

  java.util.List<ValidacaoEntity> findAllByReferenciaNameAndTipoAccaoAndEstado(String referenciaName, String tipoAccao, Estado estado);

  /** As validações de um registo, da mais recente para a mais antiga. */
  java.util.List<ValidacaoEntity> findAllByReferenciaUuidAndReferenciaNameAndTipoAccaoAndEstadoInOrderByIdDesc(
      UUID referenciaUuid, String referenciaName, String tipoAccao, java.util.Collection<Estado> estados);

  @Modifying
  @Transactional
  @Query("""
          UPDATE ValidacaoEntity v
             SET v.estado = :novoEstado
           WHERE v.tipoAccao = :tipoAccao
             AND v.referenciaName = :referenciaName
             AND v.referenciaUuid IN :referenciaIds
             AND v.estado = :estadoAtual
      """)
  int updateValidationsForRegularization(
      @Param("novoEstado") Estado novoEstado,
      @Param("tipoAccao") String tipoAccao,
      @Param("referenciaName") String referenciaName,
      @Param("referenciaIds") List<String> referenciaIds,
      @Param("estadoAtual") Estado estadoAtual
  );

  /** Validações de um funcionário em certos estados e referências (guard "uma ação laboral de cada vez"). */
  List<ValidacaoEntity> findByFunId_UuidAndEstadoInAndReferenciaNameIn(UUID funUuid, java.util.Collection<Estado> estados,
      java.util.Collection<String> referencias);

  /** SOAT restaurado: as linhas são apagadas e recriadas, logo as validações pendentes deixam de ter alvo. */
  @Modifying
  @Query("""
      UPDATE ValidacaoEntity v
         SET v.estado = cv.inps.rh.shared.application.constants.Estado.I
       WHERE v.referenciaName = 'SOAT'
         AND v.estado = cv.inps.rh.shared.application.constants.Estado.P
         AND v.referenciaId IN (SELECT s.id FROM SoatDetalheEntity s WHERE s.soat.id = :soatId)
      """)
  int anularPendentesDeSoat(@Param("soatId") Long soatId);
}
