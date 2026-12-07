package cv.inps.rh.funcionario.application.service.historicolaboral;

import cv.inps.rh.funcionario.application.commands.AtualizarRelacaoLaboralCommand;
import cv.inps.rh.funcionario.application.commands.EditarSituacaoLaboralCommand;
import cv.inps.rh.funcionario.application.commands.NovaRelacaoLaboralCommand;
import cv.inps.rh.funcionario.application.dto.RelacaoLaboralDTO;
import cv.inps.rh.funcionario.application.dto.RelacaoLaboralReqDTO;
import cv.inps.rh.funcionario.application.queries.GetRelacaoLaboralByTiprelUuidQuery;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.funcionario.infrastructure.mappers.DefinicaoRemuneracaoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.funcionario.application.service.helper.TipoRelRemPagHelper;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.ValidationUtil;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class HistoricoLaboralWriteService {

  @PersistenceContext
  private EntityManager entityManager;

  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final SituacaoLaboralEntityRepository situacaoLaboralEntityRepository;
  private final ProcessamentoFuncionarioRepository processamentoFuncionarioRepository;


  /**
   * "Editar Situação Laboral" (spec §1.2): só para relações laborais JÁ processadas. Altera apenas a
   * Data Fim e a Observação da situação laboral (situação, motivo e data início ficam como estão).
   * Sem processamento usa-se "Editar Relação Laboral" (GestaoRelacaoLaboralService#atualizar).
   */
  @Transactional
  public SuccessResponseDTO editarSituacao(EditarSituacaoLaboralCommand command) {
    var dto = command.getRelacaolaboral();
    var idFunc = IdentificadorUnico.from(command.getIdFuncionario()).valor();
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(idFunc);

    var relacionamento = tiposRelacionamentoEntityRepository
        .findByUuid(UUID.fromString(command.getTiprelUuid()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Histórico Laboral não encontrado"));

    if (relacionamento.getFunId() == null || !relacionamento.getFunId().getId().equals(funcionario.getId()))
      throw IgrpResponseStatusException.badRequest("Histórico laboral não pertence ao funcionário");

    if (relacionamento.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest(
          "Só se edita a situação de uma relação laboral validada (esta está pendente, em correção ou inativa).");
    if (!processamentoFuncionarioRepository.existsByTiprel_Id(relacionamento.getId()))
      throw IgrpResponseStatusException.badRequest(
          "A relação laboral ainda não tem processamento salarial: use \"Editar Relação Laboral\".");

    var sitLab = relacionamento.getSituacLaboralId();
    if (sitLab == null)
      throw IgrpResponseStatusException.badRequest("A relação laboral não tem situação laboral associada.");

    var dataFim = dto == null ? null : dto.getDataFimSituacao();
    if (dataFim != null && sitLab.getDataInicio() != null && dataFim.isBefore(sitLab.getDataInicio()))
      throw IgrpResponseStatusException.badRequest("A Data Fim não pode ser anterior à Data Início da situação.");

    // Só estes dois campos; vazio limpa (o formulário envia sempre os dois).
    sitLab.setDataFim(dataFim);
    sitLab.setObs(dto == null ? null : ValidationUtil.trimToNull(dto.getObservacao()));
    situacaoLaboralEntityRepository.save(sitLab);

    return new SuccessResponseDTO(true, relacionamento.getUuid().toString(), "Situação laboral actualizada.", List.of());
  }
}
