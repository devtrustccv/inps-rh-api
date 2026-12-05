package cv.inps.rh.shared.infrastructure.persistence.repository;

import cv.inps.rh.shared.infrastructure.persistence.entity.RhVMapaDgtEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface RhVMapaDgtEntityRepository extends JpaRepository<RhVMapaDgtEntity, RhVMapaDgtEntity.Chave> {

  /** Mapa DGT das ilhas escolhidas, pela ordem da coluna Linha. */
  List<RhVMapaDgtEntity> findByIlhaIdInOrderByLinhaAscNomeAsc(Collection<Long> ilhaIds);

  /** Mapa DGT de todas as ilhas. */
  List<RhVMapaDgtEntity> findAllByOrderByLinhaAscNomeAsc();
}
