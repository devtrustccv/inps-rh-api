package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamSituacaoEntity;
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
public interface ParamSituacaoEntityRepository extends JpaRepository<ParamSituacaoEntity, Long>, JpaSpecificationExecutor<ParamSituacaoEntity> {

  default ParamSituacaoEntity findByIdOrThrow(Long id) {
    return this.findById(id)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND,
            "Situação/parametrização não encontrada para o id: " + id));
  }

  List<ParamSituacaoEntity> findAllByEstado(Estado estado);

  /** Há outra situação com a mesma descrição e classificação/área, no mesmo estado? */
  @Query("""
      select count(e) > 0 from ParamSituacaoEntity e
      where lower(trim(e.nome)) = :nome
        and ((:area is null and e.classificacaoArea is null) or e.classificacaoArea = :area)
        and e.estado = :estado and (:id is null or e.id <> :id)""")
  boolean existsDescricaoAreaDuplicada(@Param("nome") String nome, @Param("area") String area,
                                       @Param("estado") Estado estado, @Param("id") Long id);

  Optional<ParamSituacaoEntity> findByUuid(UUID uuid);

  default ParamSituacaoEntity findByUuidOrThrow(UUID uuid) {
    return this.findByUuid(uuid)
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "ParamSitLaboralEntity not found for id: " + uuid));
  }

  List<ParamSituacaoEntity> findAllByNome(final String nome);

  Optional<ParamSituacaoEntity> findByCodigo(final String codigo);

  List<ParamSituacaoEntity> findAllByFlgSituacaoLaboralAndEstado(
      Integer flgSituacaoLaboral,
      Estado estado
  );

  List<ParamSituacaoEntity> findByFlgAusenciaAndTipoAusencia(Integer flgAusencia, String tipoAusencia);


}
