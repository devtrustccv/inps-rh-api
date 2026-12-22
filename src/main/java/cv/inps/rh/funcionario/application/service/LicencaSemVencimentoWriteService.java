package cv.inps.rh.funcionario.application.service;

import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.service.detalhe.DossierCampos;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoResposta;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.detalhe.DetalheAlteracoes;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SituacaoLaboralEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.AusenciaEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.FuncionarioEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ProcessamentoFuncionarioRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.SituacaoLaboralEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TiposRelacionamentoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ValidacaoDetalheEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ValidacaoEntityRepository;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Editar e Eliminar da lista "Licença S/Vencimento" (spec transações, Processamento Salarial).
 *
 * <p>A licença é uma situação laboral LIC_SV registada pelo fluxo Alterar Situação Laboral: ou editou
 * no próprio registo a situação da relação laboral atual (relação ainda sem processamento), ou fechou
 * a relação atual e abriu uma nova só para a licença. Por isso as duas ações trabalham sobre a
 * licença em vigor (a situação da relação laboral atual) e passam pela validação:
 * <ul>
 *   <li>Editar: sem processamento edita tudo (datas e observação); com processamento só a Data Fim.
 *   A validação é uma alteração (UPDATE / ESTADO_COLABORADOR) decidida como as outras alterações de
 *   situação laboral.</li>
 *   <li>Eliminar: só sem processamento. Por validar (P/C) sai logo; validada gera um pedido de
 *   eliminação. Eliminar repõe a situação anterior: reabre a relação anterior ou repõe a situação
 *   que a licença substituiu, a partir do "antes" congelado nas validações.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class LicencaSemVencimentoWriteService implements EliminacaoRegisto {

  private static final String CODIGO_LICENCA = "LIC_SV";
  private static final String REFERENTE_SITUACAO = "SITUACAO_LABORAL";
  private static final String CAMPO_SITUACAO = "situacaoLaboralId";

  private final AlterarSituacaoLaboralWriteService situacaoService;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;
  private final FuncionarioRules funcionarioRules;
  private final DetalheAlteracoes detalheAlteracoes;
  private final DossierCampos dossierCampos;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final SituacaoLaboralEntityRepository situacaoLaboralEntityRepository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final ProcessamentoFuncionarioRepository processamentoFuncionarioRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final ValidacaoDetalheEntityRepository validacaoDetalheEntityRepository;
  private final AusenciaEntityRepository ausenciaEntityRepository;
  private final FuncionarioEntityRepository funcionarioEntityRepository;

  // ------------------------------------------------------------------------------------------ editar

  @Transactional
  public Map<String, ?> editar(UUID situacaoUuid, String dataInicioTxt, String dataFimTxt, String observacao) {
    var licenca = licencaEmVigor(situacaoUuid);
    var situacao = licenca.situacao();
    var funcionario = licenca.funcionario();

    if (situacao.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest(
          "A licença ainda não foi validada: corrija-a no fluxo de validação da situação laboral.");
    garantirSemPendentes(funcionario, situacao);

    boolean processada = processada(situacao);
    var dataInicio = processada ? situacao.getDataInicio()
        : DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(dataInicioTxt));
    if (dataInicio == null)
      throw IgrpResponseStatusException.badRequest("A data início é obrigatória (ou tem um formato inválido).");
    var dataFim = DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(dataFimTxt));
    if (dataFim == null && Integer.valueOf(1).equals(situacao.getSituacaoLaboralId().getFlgAusencia()))
      throw IgrpResponseStatusException.badRequest("A data fim é obrigatória na Licença Sem Vencimento.");
    if (dataFim != null && dataFim.isBefore(dataInicio))
      throw IgrpResponseStatusException.badRequest("A data fim não pode ser anterior à data início.");
    var obs = processada ? situacao.getObs() : ValidationUtil.trimToNull(observacao);

    if (Objects.equals(dataInicio, situacao.getDataInicio()) && Objects.equals(dataFim, situacao.getDataFim())
        && Objects.equals(obs, situacao.getObs())) {
      return Map.of("id", situacao.getUuid().toString(), "mensagem", "Licença sem alterações.");
    }

    var antes = detalheAlteracoes.capturar(dossierCampos.situacaoLaboral(), situacao);
    situacao.setDataInicio(dataInicio);
    situacao.setDataFim(dataFim);
    situacao.setObs(obs);
    situacao.setEstado(Estado.P);
    situacaoLaboralEntityRepository.save(situacao);

    var validacao = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.UPDATE.name(),
        Referencia.ESTADO_COLABORADOR.name(), Estado.P);
    validacao.setFunId(funcionario);
    validacao.setTiprelId(licenca.tiprel());
    validacao.setReferenciaUuid(situacao.getUuid());
    funcionario.getValidacoes().add(validacao);
    funcionario.setEstadoValidacao(Estado.P.name());
    funcionarioEntityRepository.saveAndFlush(funcionario);
    situacaoService.congelarDetalhe(validacao, antes, situacao);
    situacaoService.sincronizarDatasDaSituacao(situacao, licenca.tiprel());

    return Map.of("id", situacao.getUuid().toString(), "mensagem", processada
        ? "Data fim da licença alterada e enviada para validação (a licença já tem processamento)."
        : "Licença alterada e enviada para validação.");
  }

  // ---------------------------------------------------------------------------------------- eliminar

  @Transactional
  public Map<String, ?> eliminar(UUID situacaoUuid) {
    var licenca = licencaEmVigor(situacaoUuid);
    var situacao = licenca.situacao();
    var funcionario = licenca.funcionario();

    garantirSemProcessamento(situacao);
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(situacao.getUuid(), Referencia.ESTADO_COLABORADOR);

    // Por validar: só sai logo se o que está pendente é o próprio registo da licença.
    var pendente = validacaoEntityRepository
        .findAllByReferenciaUuidAndReferenciaNameAndTipoAccaoAndEstadoInOrderByIdDesc(situacao.getUuid(),
            Referencia.ESTADO_COLABORADOR.name(), TipoAcao.UPDATE.name(), List.of(Estado.P, Estado.C))
        .stream().findFirst().orElse(null);
    if (pendente != null) {
      if (!eRegistoDaLicenca(pendente))
        throw IgrpResponseStatusException.badRequest(
            "A licença tem uma alteração pendente de validação: decida-a antes de eliminar.");
      reporSituacaoAnterior(licenca);
      pendente.setEstado(Estado.E);
      validacaoEntityRepository.save(pendente);
      funcionario.setEstadoValidacao(Estado.A.name());
      funcionarioEntityRepository.save(funcionario);
      return EliminacaoResposta.de(true, situacao.getUuid(), null);
    }

    if (situacao.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Esta licença não está ativa e não pode ser eliminada.");
    garantirSemPendentes(funcionario, situacao);
    var pedido = eliminacaoValidacaoService.pedir(funcionario, licenca.tiprel(), Referencia.ESTADO_COLABORADOR,
        situacao.getId(), situacao.getUuid(), DossierCampos.T_SITUACAO_LABORAL, dossierCampos.situacaoLaboral(),
        situacao);
    return EliminacaoResposta.de(false, situacao.getUuid(), pedido);
  }

  @Override
  public Referencia referencia() {
    return Referencia.ESTADO_COLABORADOR;
  }

  /** Eliminação aprovada pelo validador: repõe a situação anterior à licença. */
  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    var licenca = licencaEmVigor(referenciaUuid);
    if (licenca.situacao().getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Esta licença não está ativa e não pode ser eliminada.");
    garantirSemProcessamento(licenca.situacao());
    reporSituacaoAnterior(licenca);
  }

  // ------------------------------------------------------------------------------------------ apoio

  private record Licenca(SituacaoLaboralEntity situacao, TiposRelacionamentoEntity tiprel,
                         FuncionarioEntity funcionario) {
  }

  /** A licença tem de ser a situação da relação laboral atual do colaborador. */
  private Licenca licencaEmVigor(UUID situacaoUuid) {
    var situacao = situacaoLaboralEntityRepository.findByUuid(situacaoUuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Licença não encontrada."));
    if (situacao.getEstado() == Estado.E)
      throw IgrpResponseStatusException.badRequest("Esta licença já foi eliminada.");
    if (situacao.getSituacaoLaboralId() == null
        || !CODIGO_LICENCA.equals(situacao.getSituacaoLaboralId().getCodigo()))
      throw IgrpResponseStatusException.badRequest("Esta situação laboral não é uma Licença Sem Vencimento.");

    var relacoes = tiposRelacionamentoEntityRepository
        .findAllBySituacLaboralId_IdAndEstadoNot(situacao.getId(), Estado.E);
    var funcionario = relacoes.stream().map(TiposRelacionamentoEntity::getFunId).filter(Objects::nonNull)
        .findFirst()
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("A licença não tem relação laboral."));
    var atual = funcionarioRules.getTipoRelacionamentoAtualOrNull(funcionario.getUuid());
    if (atual == null || atual.getSituacLaboralId() == null
        || !Objects.equals(atual.getSituacLaboralId().getId(), situacao.getId()))
      throw IgrpResponseStatusException.badRequest(
          "Só a licença em vigor (situação laboral atual do colaborador) pode ser alterada ou eliminada.");
    return new Licenca(situacao, atual, funcionario);
  }

  /** Há processamento salarial numa relação laboral que use esta licença. */
  private boolean processada(SituacaoLaboralEntity situacao) {
    return tiposRelacionamentoEntityRepository.findAllBySituacLaboralId_IdAndEstadoNot(situacao.getId(), Estado.E)
        .stream().anyMatch(t -> processamentoFuncionarioRepository.existsByTiprel_Id(t.getId()));
  }

  private void garantirSemProcessamento(SituacaoLaboralEntity situacao) {
    if (processada(situacao))
      throw IgrpResponseStatusException.badRequest(
          "A licença já tem processamento salarial e não pode ser eliminada.");
  }

  private void garantirSemPendentes(FuncionarioEntity funcionario, SituacaoLaboralEntity situacao) {
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(situacao.getUuid(), Referencia.ESTADO_COLABORADOR);
    if (funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.UPDATE, Referencia.ESTADO_COLABORADOR)
        || funcionarioRules.temValidacaoPorCorrigir(funcionario.getUuid(), TipoAcao.UPDATE,
        Referencia.ESTADO_COLABORADOR))
      throw IgrpResponseStatusException.badRequest(
          "Já existe uma alteração de situação laboral pendente de validação para este colaborador.");
    funcionarioRules.garantirSemAcaoLaboralPendente(funcionario.getUuid(), Referencia.ESTADO_COLABORADOR);
  }

  /** A validação que registou a licença: a que mudou a situação laboral para LIC_SV. */
  private boolean eRegistoDaLicenca(ValidacaoEntity validacao) {
    return validacaoDetalheEntityRepository.findByValidacaoId_UuidIn(List.of(validacao.getUuid())).stream()
        .anyMatch(d -> CAMPO_SITUACAO.equals(d.getCampo()));
  }

  /**
   * Desfaz a licença. Se a relação foi aberta por ela, essa relação e a situação saem (E) e a relação
   * anterior volta a ser a atual. Se a licença editou a situação no próprio registo, repõem-se os
   * valores "antes" das validações da licença, da mais recente até à do registo. A ausência sai.
   */
  private void reporSituacaoAnterior(Licenca licenca) {
    var situacao = licenca.situacao();
    var tiprel = licenca.tiprel();

    ausenciaEntityRepository.findAllByReferenciaNameAndReferenciaId(REFERENTE_SITUACAO, situacao.getId())
        .forEach(a -> {
          a.setEstado(Estado.E);
          ausenciaEntityRepository.save(a);
        });

    if (situacaoService.eNovaRelacaoDaSituacao(tiprel, situacao)) {
      var anterior = tiprel.getTiprelId();
      anterior.setEstActAdm(1);
      anterior.setDataFim(null);
      tiposRelacionamentoEntityRepository.save(anterior);
      tiprel.setEstActAdm(0);
      tiprel.setEstado(Estado.E);
      tiposRelacionamentoEntityRepository.save(tiprel);
      situacao.setEstado(Estado.E);
      situacaoLaboralEntityRepository.save(situacao);
      return;
    }

    var validacoes = validacaoEntityRepository
        .findAllByReferenciaUuidAndReferenciaNameAndTipoAccaoAndEstadoInOrderByIdDesc(situacao.getUuid(),
            Referencia.ESTADO_COLABORADOR.name(), TipoAcao.UPDATE.name(), List.of(Estado.A, Estado.P, Estado.C));
    var registo = validacoes.stream().filter(this::eRegistoDaLicenca).findFirst()
        .orElseThrow(() -> IgrpResponseStatusException.badRequest(
            "Não há registo da situação anterior à licença para a repor: corrija a situação laboral no dossiê."));
    for (var v : validacoes) {
      situacaoService.reporSituacaoAnterior(situacao, v);
      if (v == registo) break;
    }
    situacao.setEstado(Estado.A);
    situacaoLaboralEntityRepository.save(situacao);
    tiprel.setFlgProcessa(situacao.getSituacaoLaboralId() != null
        && Integer.valueOf(0).equals(situacao.getSituacaoLaboralId().getFlgRemuneracao()) ? 0 : 1);
    tiposRelacionamentoEntityRepository.save(tiprel);
  }
}
