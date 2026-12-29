package cv.inps.rh.configuracao.application.services;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.dto.EquipamentoListRequestDTO;
import cv.inps.rh.configuracao.application.dto.EquipamentoRequestDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.infrastructure.persistence.entity.EquipamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.EquipamentoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ParamLocalTrabEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.UpsEntityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

@Transactional
@Service
@RequiredArgsConstructor
public class EquipamentoService {

  private final ParamLocalTrabEntityRepository localRepository;
  private final EquipamentoEntityRepository equipamentoEntityRepository;
  private final UpsEntityRepository upsEntityRepository;

  public void save(String localId, EquipamentoListRequestDTO dto) {

    var local = localRepository.findByUuidOrThrow(UUID.fromString(localId));
    // Os equipamentos ficam associados à UPS do local; com a UPS opcional, um local sem UPS não os aceita.
    if (local.getUpsId() == null)
      throw IgrpResponseStatusException.badRequest("O local de trabalho não tem UPS: indique a UPS antes de associar equipamentos.");

    validarIdsEquipamento(dto);

    var data = new ArrayList<EquipamentoEntity>();

    for (var obj : dto.getEquipamentos()) {

      final EquipamentoEntity equipment;
      if (StringUtils.hasText(obj.getId())) {
        equipment = equipamentoEntityRepository.findByUuidOrThrow(UUID.fromString(obj.getId()));
      } else {
        equipment = new EquipamentoEntity();
        equipment.setUuid(UuidCreator.getTimeOrderedEpoch());
        equipment.setEstado(Estado.A);
      }
      equipment.setIdEquipamento(obj.getIdEquipamento());
      equipment.setLocal(obj.getDescricaoLocal());
      equipment.setIpAddress(obj.getIpAddress());
      equipment.setTipo(obj.getTipo());
      equipment.setPicagem(obj.getPicagem());
      equipment.setIdUps(local.getUpsId());
      equipment.setTpMovimento(obj.getDescricaoTipoMovimento());
      equipment.setTpMovimentoDesc(obj.getTipoMovimento());
      data.add(equipment);
    }

    equipamentoEntityRepository.saveAll(data);
  }

  public EquipamentoListRequestDTO getEquipmentsByLocalId(String localId) {

    var local = localRepository.findByUuidOrThrow(UUID.fromString(localId));

    var response = new ArrayList<EquipamentoRequestDTO>();
    // Local sem UPS (opcional) → sem equipamentos.
    var data = local.getUpsId() == null
        ? java.util.List.<EquipamentoEntity>of()
        : equipamentoEntityRepository.findAllByIdUps_idAndEstado(local.getUpsId().getId(), Estado.A);

    for (var obj : data) {
      var equipment = new EquipamentoRequestDTO();
      equipment.setId(obj.getUuid().toString());
      equipment.setIdEquipamento(obj.getIdEquipamento());
      equipment.setDescricaoLocal(obj.getLocal());
      equipment.setIpAddress(obj.getIpAddress());
      equipment.setTipo(obj.getTipo());
      equipment.setPicagem(obj.getPicagem());
      equipment.setTipoMovimento(obj.getTpMovimento());
      equipment.setDescricaoTipoMovimento(obj.getTpMovimentoDesc());
      response.add(equipment);
    }

    return new EquipamentoListRequestDTO(response);
  }

  /**
   * O ID_EQUIPAMENTO é único na BD (RH_ID_EQUIP_UNIQ): um id repetido, no pedido ou já gravado noutro
   * equipamento, rebentava na gravação com 500. Responde 409 com o id em causa.
   */
  private void validarIdsEquipamento(EquipamentoListRequestDTO dto) {
    var vistos = new HashSet<String>();
    for (var obj : dto.getEquipamentos()) {
      var idEquipamento = obj.getIdEquipamento() == null ? "" : obj.getIdEquipamento().trim();
      obj.setIdEquipamento(idEquipamento);
      var chave = idEquipamento.toUpperCase();
      if (!vistos.add(chave))
        throw IgrpResponseStatusException.conflict("O id de equipamento «" + idEquipamento + "» está repetido na lista.");
      var uuid = StringUtils.hasText(obj.getId()) ? UUID.fromString(obj.getId()) : null;
      if (equipamentoEntityRepository.existsIdEquipamentoDuplicado(chave, uuid))
        throw IgrpResponseStatusException.conflict("Já existe um equipamento com o id «" + idEquipamento + "».");
    }
  }
}
