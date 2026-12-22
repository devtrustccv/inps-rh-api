package cv.inps.rh.funcionario.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.commands.AlterarSituacaoLaboralCommand;
import cv.inps.rh.funcionario.application.dto.AlterarSituacaoLaboralRequest;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Alterar Situação Laboral (Inativar/Ativar Colaborador + Licença S/Vencimento e outras situações).
 * O {@link #execute} é apenas o dispatcher: cada caminho de negócio (CORRIGIR, validar, reenvio de
 * correção, registo processado/não-processado) vive no seu próprio método privado, e a lógica
 * partilhada (flg_processa, ausência, detalhe de alterações, cópia de rem/pag) está em helpers reutilizados.
 */
@Service
@RequiredArgsConstructor
public class AlterarSituacaoLaboralWriteService {

  private static final Logger LOGGER = LoggerFactory.getLogger(AlterarSituacaoLaboralWriteService.class);

  private static final String TABELA_SITUACAO = "RH_T_SITUACAO_LABORAL";

  private final cv.inps.rh.shared.application.detalhe.DetalheAlteracoes detalheAlteracoes;
  private final cv.inps.rh.funcionario.application.service.detalhe.DossierCampos dossierCampos;
  private static final String REFERENTE_SITUACAO = "SITUACAO_LABORAL";

  // Domínio ESTADO_CONTRATO (RH_T_PARAM_SITUACAO.FLG_ESTADO_CONTRATO): A=Ativo, C=Cessado, S=Suspenso.
  // A spec DOSSIÊ (01/09) tornou esta flag a fonte de verdade do estado do colaborador — a decisão
  // deixa de estar presa ao CODIGO da situação (ex.: APOSENTADO tem flag C e também cessa).
  private static final String ESTADO_CONTRATO_ATIVO = "A";
  private static final String ESTADO_CONTRATO_CESSADO = "C";

  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final ParamSituacaoEntityRepository paramSitLaboralEntityRepository;
  private final SituacaoLaboralEntityRepository situacaoLaboralEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final ParamSituacaoDetalheEntityRepository paramSituacaoDetalheEntityRepository;
  private final TipoRelRemPagEntityRepository tipoRelRemPagEntityRepository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final AusenciaEntityRepository ausenciaEntityRepository;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final ValidacaoDetalheEntityRepository validacaoDetalheEntityRepository;
  private final ContratoHistoricoWriteService contratoHistoricoWriteService;
  private final cv.inps.rh.shared.infrastructure.persistence.repository.DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoEntityRepository;
  private final cv.inps.rh.shared.infrastructure.persistence.repository.DefPagamentoEntityRepository defPagamentoEntityRepository;

  @Transactional
  public SuccessResponseDTO execute(AlterarSituacaoLaboralCommand command) {

    var dto = command.getAlterarsituacaolaboral();
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(IdentificadorUnico.from(command.getId()).valor());

    // CORRIGIR (checker devolve ao maker): situação/validação P -> C, SEM aplicar payload.
    if (EstadoValidacao.CORRIGIR.equals(dto.getValidar())) {
      return devolverParaCorrecao(funcionario);
    }

    if (dto.getSituacaoLaboralId() == null) {
      throw IgrpResponseStatusException.badRequest("A situação laboral é obrigatória.");
    }
    var param = paramSitLaboralEntityRepository.getReferenceById(dto.getSituacaoLaboralId());
    var motivo = dto.getMotivoId() != null
        ? paramSituacaoDetalheEntityRepository.getReferenceById(dto.getMotivoId()) : null;

    boolean estaPorCorrigir = funcionarioRules.temValidacaoPorCorrigir(funcionario.getUuid(), TipoAcao.UPDATE,
        Referencia.ESTADO_COLABORADOR);
    if (estaPorCorrigir && dto.getValidar() != null) {
      throw IgrpResponseStatusException.badRequest(
          "Situação laboral em correção: não pode ser validada. Corrija e reenvie primeiro.");
    }
    if (dto.getValidar() != null && !funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.UPDATE,
        Referencia.ESTADO_COLABORADOR)) {
      throw IgrpResponseStatusException.badRequest(
          "O funcionário '%s' não possui uma validação pendente de alteração de situação laboral."
              .formatted(funcionario.getNome()));
    }

    // CHECKER: aprovar (SIM) ou rejeitar (NAO).
    if (dto.getValidar() != null) {
      // B26: aprovar uma cessação precisa da data (só no SIM; rejeitar não aplica datas).
      if (EstadoValidacao.SIM.equals(dto.getValidar())) guardDataFimObrigatoriaEmCessacao(param, dto);
      return validar(dto, funcionario, param, motivo);
    }

    // MAKER: guards do registo/reenvio.
    // Licença S/Vencimento com eliminação pedida: a situação em vigor não muda até o validador decidir.
    if (funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.DELETE, Referencia.ESTADO_COLABORADOR))
      throw IgrpResponseStatusException.badRequest(
          "Existe um pedido de eliminação da situação laboral pendente de validação para este colaborador.");
    if (!estaPorCorrigir) {
      // M9 (QA 27/11): com uma alteração já pendente, avisa em vez de responder "sem alterações".
      if (funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.UPDATE, Referencia.ESTADO_COLABORADOR))
        throw IgrpResponseStatusException.badRequest(
            "Já existe uma alteração de situação laboral pendente de validação para este colaborador.");
      funcionarioRules.garantirSemAcaoLaboralPendente(funcionario.getUuid(), Referencia.ESTADO_COLABORADOR); // grupo relação laboral (QA 27/11)
    }
    // Spec (LSV): o motivo só é obrigatório se a situação tiver motivos — LIC_SV não tem nenhum.
    if (dto.getMotivoId() == null
        && paramSituacaoDetalheEntityRepository.existsBySituacaoId_IdAndEstado(dto.getSituacaoLaboralId(), Estado.A)) {
      throw IgrpResponseStatusException.badRequest("O motivo da alteração da situação laboral é obrigatório.");
    }
    guardComboInativarAtivar(estaPorCorrigir, param, funcionario);
    guardDataFimObrigatoriaEmAusencia(param, dto);
    guardDataFimObrigatoriaEmCessacao(param, dto);

    var dataInicio = DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(dto.getDataInicio()));
    if (dataInicio == null) {
      throw IgrpResponseStatusException.badRequest("A data início é obrigatória (ou tem um formato inválido).");
    }
    var dataFim = DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(dto.getDataFim()));
    if (dataFim != null && dataFim.isBefore(dataInicio)) {
      throw IgrpResponseStatusException.badRequest("A data fim não pode ser anterior à data início.");
    }
    var tiprelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    funcionarioRules.garantirEditavel(tiprelAtual.getEstado());

    // Maker reenvia a correção (C -> P): edita in place o registo devolvido e reabre para validação.
    if (estaPorCorrigir) {
      return reenviarCorrecao(dto, funcionario, param, motivo, dataInicio, dataFim, tiprelAtual);
    }

    var situacaoAtual = tiprelAtual.getSituacLaboralId();
    // DC-016: uma situação rejeitada (I) não é a "atual" para efeitos de comparação — um novo pedido
    // igual ao rejeitado tem de voltar a ir a validação, nunca responder "sem alterações".
    boolean situacaoRejeitada = situacaoAtual != null && situacaoAtual.getEstado() == Estado.I;
    if (!situacaoRejeitada && !mudouSituacaoOuMotivo(situacaoAtual, dto)) {
      return new SuccessResponseDTO(true, funcionario.getUuid().toString(), "Situação laboral sem alterações.", List.of());
    }

    // Só há novo registo quando o tiprel atual já foi processado; senão, UPDATE in place.
    return tiprelAtual.getUltProc() != null
        ? registarProcessado(dto, funcionario, param, motivo, dataInicio, dataFim, tiprelAtual)
        : registarNaoProcessado(dto, funcionario, param, motivo, dataInicio, dataFim, tiprelAtual, situacaoAtual);
  }

  // ------------------------------------------------------------------------------------------------
  // Caminhos de negócio
  // ------------------------------------------------------------------------------------------------

  /** Checker devolve ao maker: situação pendente P -> C e validação P -> C. */
  private SuccessResponseDTO devolverParaCorrecao(FuncionarioEntity funcionario) {
    var tiprel = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    var situacao = tiprel.getSituacLaboralId();
    if (situacao == null || situacao.getEstado() != Estado.P
        || !funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.UPDATE, Referencia.ESTADO_COLABORADOR)) {
      throw IgrpResponseStatusException.badRequest(
          "Não há alteração de situação laboral pendente para devolver para correção.");
    }
    funcionarioRules.devolverParaCorrecao(situacao.getUuid(), Estado.P, Referencia.ESTADO_COLABORADOR);
    situacao.setEstado(Estado.C);
    tiprel.setEstado(Estado.C);
    funcionario.setEstadoValidacao(Estado.C.name());
    funcionarioEntityRepository.saveAndFlush(funcionario);
    LOGGER.info("[CORRIGIR] ESTADO_COLABORADOR devolvido para correção (situacao={}).", situacao.getUuid());
    return new SuccessResponseDTO(true, funcionario.getUuid().toString(),
        "Situação laboral devolvida para correção.", List.of());
  }

  /** Checker aprova (SIM -> A) ou rejeita (NAO -> I) a alteração pendente. */
  private SuccessResponseDTO validar(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      ParamSituacaoEntity param, ParamSituacaoDetalheEntity motivo) {
    var estado = dto.getValidar().equals(EstadoValidacao.SIM) ? Estado.A : Estado.I;

    var tiprelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    // Só o ramo "processado" cria um NOVO tiprel pendente (estado=P) que fechou o anterior; no ramo
    // "não processado" o tiprel fica estado=A e nada foi fechado — logo a rejeição não reabre nada.
    boolean tiprelEraPendente = tiprelAtual.getEstado() == Estado.P;
    // Rejeitar a ALTERACAO nao invalida o VINCULO: no ramo "nao processado" o tiprel corrente estava A e
    // nada foi fechado, logo tem de continuar A (e o que o comentario acima sempre declarou). Carimba-lo
    // I deixava o vinculo corrente de um colaborador activo marcado como historico e, com o guard
    // garantirEditavel activo, bloqueava todo o dossie por causa de um simples NAO do checker.
    tiprelAtual.setEstado(estado == Estado.I && !tiprelEraPendente ? Estado.A : estado);

    var validacaoPendente = funcionario.getValidacoes().stream()
        .filter(v -> v.getEstado() == Estado.P)
        .filter(v -> Referencia.ESTADO_COLABORADOR.name().equals(v.getReferenciaName())
            && TipoAcao.UPDATE.name().equals(v.getTipoAccao()))
        .findFirst()
        .orElse(null);

    var situacao = tiprelAtual.getSituacLaboralId();
    if (estado == Estado.I && !tiprelEraPendente && validacaoPendente != null
        && reporSituacaoAnterior(situacao, validacaoPendente)) {
      // DC-016: ramo "não processado" — o registo editou IN PLACE a situação em vigor. Rejeitar tem de
      // a repor como estava (valores "antes" congelados no detalhe da validação) e mantê-la activa;
      // antes ficava com a situação pedida (estado I) e o pedido seguinte dava "sem alterações".
      situacao.setEstado(Estado.A);
      // Edição de uma Licença S/Vencimento rejeitada: ausência e relação acompanham as datas repostas.
      sincronizarDatasDaSituacao(situacao, tiprelAtual);
    } else {
      situacao.setEstado(estado);
      situacao.setMotivoSitLabId(motivo);
      situacao.setSituacaoLaboralId(param);
      situacao.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    }
    situacaoLaboralEntityRepository.save(situacao);

    if (validacaoPendente != null) validacaoPendente.setEstado(estado);

    // O ciclo de validação fechou (aprovado OU rejeitado): o registo do colaborador volta a estar
    // validado. Rejeitar a ALTERAÇÃO não invalida o REGISTO — por isso 'A' nos dois ramos, e nunca 'I'.
    funcionario.setEstadoValidacao(Estado.A.name());

    if (estado == Estado.A) {
      if (cessaContrato(param)) {
        aplicarEfeitosCessacao(dto, funcionario, tiprelAtual);
      } else if (ativaContrato(param)) {
        aplicarEfeitosReativacao(dto, funcionario, tiprelAtual);
      }
      ordemServicoWriteService.criar(funcionario, tiprelAtual, dto.getTipoOrdemServico());
    } else {
      rollbackRejeicao(funcionario, tiprelAtual, tiprelEraPendente);
    }

    // Colaborador inativo (cessação aprovada ou rejeição que repõe uma situação cessada): o
    // "Estado do Registo" acompanha e fica também inativo; reativado volta a 'A' (definido acima).
    if (funcionario.getEstado() == Estado.I) {
      funcionario.setEstadoValidacao(Estado.I.name());
    }

    funcionarioEntityRepository.save(funcionario);
    var mensagem = EstadoValidacao.SIM.equals(dto.getValidar()) ? "Situação laboral validada." : "Situação laboral rejeitada.";
    return new SuccessResponseDTO(true, funcionario.getUuid().toString(), mensagem, List.of());
  }

  /** Maker reenvia a correção devolvida (C -> P), editando o mesmo registo. */
  private SuccessResponseDTO reenviarCorrecao(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      ParamSituacaoEntity param, ParamSituacaoDetalheEntity motivo, LocalDate dataInicio, LocalDate dataFim,
      TiposRelacionamentoEntity tiprelAtual) {
    var situacao = tiprelAtual.getSituacLaboralId();
    if (situacao == null) {
      throw IgrpResponseStatusException.badRequest("Situação laboral em correção não encontrada.");
    }
    // Estado ANTES do payload: a edicao e in place e depois dela o valor anterior desaparece.
    var antesDetalhe = detalheAlteracoes.capturar(dossierCampos.situacaoLaboral(), situacao);
    situacao.setSituacaoLaboralId(param);
    situacao.setMotivoSitLabId(motivo);
    situacao.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    situacao.setDataInicio(dataInicio);
    situacao.setDataFim(dataFim);
    situacao.setEstado(Estado.P);
    tiprelAtual.setEstado(Estado.P);
    tiprelAtual.setFlgProcessa(flgProcessaDe(param));
    funcionario.setEstadoValidacao(Estado.P.name());
    var validacao = funcionarioRules.reabrirParaValidacao(situacao.getUuid(), Referencia.ESTADO_COLABORADOR);
    salvarSituacao(validacao, situacao, antesDetalhe);
    funcionarioEntityRepository.saveAndFlush(funcionario);
    return new SuccessResponseDTO(true, funcionario.getUuid().toString(),
        "Situação laboral corrigida e reenviada para validação.", List.of());
  }

  /** Registo quando o tiprel atual ainda NÃO foi processado: UPDATE in place da situação existente. */
  private SuccessResponseDTO registarNaoProcessado(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      ParamSituacaoEntity param, ParamSituacaoDetalheEntity motivo, LocalDate dataInicio, LocalDate dataFim,
      TiposRelacionamentoEntity tiprelAtual, SituacaoLaboralEntity situacaoAtual) {
    tiprelAtual.setFlgProcessa(flgProcessaDe(param));
    var validacao = garantirValidacaoPendente(funcionario, tiprelAtual, situacaoAtual);

    if (situacaoAtual != null) {
      var antesDetalhe = detalheAlteracoes.capturar(dossierCampos.situacaoLaboral(), situacaoAtual);
      situacaoAtual.setSituacaoLaboralId(param);
      situacaoAtual.setMotivoSitLabId(motivo);
      situacaoAtual.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
      situacaoAtual.setDataInicio(dataInicio);
      situacaoAtual.setDataFim(dataFim);
      situacaoAtual.setEstado(Estado.P);
      salvarSituacao(validacao, situacaoAtual, antesDetalhe);
      criarAusenciaSeAplicavel(funcionario, param, situacaoAtual, dataInicio, dataFim);
    }
    // Enviado para validação: o "Estado do Registo" da grelha passa a Pendente. NÃO se toca em
    // funcionario.estado — o colaborador continua ativo enquanto a alteração espera aprovação.
    funcionario.setEstadoValidacao(Estado.P.name());
    funcionarioEntityRepository.save(funcionario);
    return new SuccessResponseDTO(true, funcionario.getUuid().toString(), "Situação laboral actualizada.", List.of());
  }

  /** Registo quando o tiprel atual JÁ foi processado: fecha o atual e cria novo (situação + tiprel). */
  private SuccessResponseDTO registarProcessado(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      ParamSituacaoEntity param, ParamSituacaoDetalheEntity motivo, LocalDate dataInicio, LocalDate dataFim,
      TiposRelacionamentoEntity tiprelAtual) {
    // Spec DOSSIÊ 1.1 + regra do analista: anterior DATA_FIM = data início (do formulário) - 1, para o
    // relacionamento fechado terminar em inicio-1, contíguo com o novo (que abre em inicio) sem sobrepor.
    // Ramo "processado": fecha-se o tiprel atual e abre-se uma situacao NOVA. O "antes" da grelha nao
    // e null — e a situacao que estava em vigor; o aprovador tem de ver a transicao, nao "criado com".
    var antesDetalhe = detalheAlteracoes.capturar(dossierCampos.situacaoLaboral(),
        tiprelAtual.getSituacLaboralId());

    tiprelAtual.setDataFim(dataInicio.minusDays(1));
    tiprelAtual.setEstActAdm(0);

    var situacao = new SituacaoLaboralEntity();
    situacao.setUuid(UuidCreator.getTimeOrdered());
    situacao.setSituacaoLaboralId(param);
    situacao.setMotivoSitLabId(motivo);
    situacao.setContrVinculoId(tiprelAtual.getContrVinculoId());
    situacao.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    situacao.setDataInicio(dataInicio);
    situacao.setDataFim(dataFim);
    situacao.setEstado(Estado.P);
    situacaoLaboralEntityRepository.save(situacao);

    var novoTiprel = dadosContratuaisMapper.clone(tiprelAtual);
    // Spec DOSSIÊ 1.2: novo tiprel DATA_INICIO = data início (do formulário), DATA_FIM = null.
    novoTiprel.setDataInicio(dataInicio);
    novoTiprel.setDataFim(null);
    novoTiprel.setEstActAdm(1);
    novoTiprel.setTipoSituacao("MUDANCA_SITUACAO_LABORAL");
    novoTiprel.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    novoTiprel.setSituacLaboralId(situacao);
    novoTiprel.setReferente(REFERENTE_SITUACAO);
    novoTiprel.setEstado(Estado.P);
    novoTiprel.setFlgProcessa(flgProcessaDe(param));
    var tiprelPersistido = tiposRelacionamentoEntityRepository.saveAndFlush(novoTiprel);

    var validacao = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.UPDATE.name(), Referencia.ESTADO_COLABORADOR.name(), Estado.P);
    validacao.setFunId(funcionario);
    validacao.setTiprelId(tiprelPersistido);
    validacao.setReferenciaUuid(situacao.getUuid());
    funcionario.getValidacoes().add(validacao);

    funcionario.setEstado(estadoDoFuncionarioPara(param, funcionario));
    funcionario.setEstadoValidacao(Estado.P.name());
    funcionarioEntityRepository.saveAndFlush(funcionario);
    congelarDetalhe(validacao, antesDetalhe, situacao);

    copiarRemPag(tiprelAtual, tiprelPersistido);
    criarAusenciaSeAplicavel(funcionario, param, situacao, dataInicio, dataFim);

    return new SuccessResponseDTO(true, funcionario.getUuid().toString(), "Situação laboral actualizada.", List.of());
  }

  // ------------------------------------------------------------------------------------------------
  // Efeitos e helpers partilhados
  // ------------------------------------------------------------------------------------------------

  /** Cessação APROVADA → colaborador inativo (ESTADO=I) e fecho da cadeia (datas fim). */
  private void aplicarEfeitosCessacao(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      TiposRelacionamentoEntity tiprelAtual) {
    funcionario.setEstado(Estado.I);
    var dataFim = DateFormatter.stringToLocalDate(dto.getDataFim());
    tiprelAtual.setDataFim(dataFim);
    // NÃO zerar est_act_adm: o vínculo cessado continua a ser o "último/corrente" do colaborador
    // (só passa a inativo). Assim o inativo mantém-se visível na lista (RH_V_DOSSIE.ULTIMO_VINCULO=1),
    // como exige a spec (colaborador inativo visível, só com ação Ativar/Inativar). Alinhado com o
    // AlterarEstadoContratoService, que na desativação também preserva est_act_adm=1.

    var mobilidade = tiprelAtual.getMobId();
    if (mobilidade != null) mobilidade.setDataFim(dataFim);
    var carreira = tiprelAtual.getCarreiraId();
    if (carreira != null) carreira.setDataFim(dataFim);
    var contrato = tiprelAtual.getContrVinculoId();
    if (contrato != null) {
      contrato.setDataFim(dataFim);
      contratoHistoricoWriteService.fecharPorCessacao(contrato, dataFim); // M5
    }

    // Só os def DA RELAÇÃO ATUAL ainda em vigor (A/P, sem fim ou com fim posterior). Antes fechava TODOS
    // os def do colaborador, reescrevendo o fim de def antigos já terminados (histórico).
    funcionarioRules.getRemuneracoesAssociados(tiprelAtual.getId()).stream()
        .filter(r -> (r.getEstado() == Estado.A || r.getEstado() == Estado.P)
            && (r.getDataFim() == null || r.getDataFim().isAfter(dataFim)))
        .forEach(r -> r.setDataFim(dataFim));
    funcionarioRules.getPagamentosDescontosAssociados(tiprelAtual.getId()).stream()
        .filter(p -> (p.getEstado() == Estado.A || p.getEstado() == Estado.P)
            && (p.getDataFim() == null || p.getDataFim().isAfter(dataFim)))
        .forEach(p -> p.setDataFim(dataFim));
  }

  /**
   * Reativação APROVADA → colaborador ativo (ESTADO=A) e reabertura da cadeia (datas fim a null).
   * Simétrico de {@link #aplicarEfeitosCessacao}: sem isto, aprovar um "Ativar" marcava a situação e a
   * validação como A mas deixava o colaborador em I com o vínculo fechado — metade do ecrã
   * Ativar/Inativar não funcionava.
   *
   * <p>Tal como na cessação, NÃO se mexe em est_act_adm: o vínculo continua a ser o corrente.
   *
   * <p>Limitação conhecida: a cessação sobrescreve {@code contrato.DATA_FIM} com a data de cessação, pelo
   * que o termo original de um contrato a prazo já se perdeu nesse momento e não é recuperável aqui.
   * Reabrir (null) é o menos errado — deixar a data da cessação descreveria um contrato terminado por um
   * evento que foi revertido. Ver o achado da edição in-place no handoff.
   */
  private void aplicarEfeitosReativacao(AlterarSituacaoLaboralRequest dto, FuncionarioEntity funcionario,
      TiposRelacionamentoEntity tiprelAtual) {
    // B21 (QA 27/11): a reativação abre uma NOVA relação a partir da data de reativação, até ao termo
    // previsto do contrato (contrato a termo) ou em aberto (indeterminado). A relação cessada fica
    // fechada na data da cessação — o hiato fica no histórico. Antes anulava DATA_FIM em toda a cadeia
    // (o contrato a termo ficava sem fim e o período da cessação desaparecia).
    funcionario.setEstado(Estado.A);
    var inicio = DateFormatter.stringToLocalDate(dto.getDataInicio());
    if (inicio == null) inicio = LocalDate.now();
    var fimCessacao = tiprelAtual.getDataFim();
    var contrato = tiprelAtual.getContrVinculoId();
    LocalDate termo = contrato != null ? contratoHistoricoWriteService.fimPrevisto(contrato) : null;
    if (termo != null && termo.isBefore(inicio)) termo = null; // termo já passado: fica em aberto

    var novo = dadosContratuaisMapper.clone(tiprelAtual);
    novo.setDataInicio(inicio);
    novo.setDataFim(termo);
    novo.setEstActAdm(1);
    novo.setEstado(Estado.A);
    novo.setTipoSituacao("REATIVACAO");
    novo.setReferente(REFERENTE_SITUACAO);
    novo.setTiprelId(tiprelAtual);
    novo = tiposRelacionamentoEntityRepository.saveAndFlush(novo);
    tiprelAtual.setEstActAdm(0);

    if (contrato != null) {
      contrato.setDataFim(termo);
      contratoHistoricoWriteService.registrarReativacao(contrato, inicio, termo);
    }
    var carreira = tiprelAtual.getCarreiraId();
    if (carreira != null) carreira.setDataFim(termo);
    var mobilidade = tiprelAtual.getMobId();
    if (mobilidade != null) mobilidade.setDataFim(null);

    // Os def que a cessação fechou (A, fim = data da cessação) renascem como CÓPIAS para o novo período,
    // ligadas à nova relação; os originais mantêm o fim da cessação (histórico).
    final var novoTiprel = novo;
    final var fimNovo = termo;
    final var inicioNovo = inicio;
    var novasRem = new java.util.ArrayList<cv.inps.rh.shared.infrastructure.persistence.entity.DefinicaoRemuneracaoEntity>();
    var novosPag = new java.util.ArrayList<cv.inps.rh.shared.infrastructure.persistence.entity.DefPagamentoEntity>();
    funcionarioRules.getRemuneracoesAssociados(tiprelAtual.getId()).stream()
        .filter(r -> r.getEstado() == Estado.A && java.util.Objects.equals(r.getDataFim(), fimCessacao))
        .forEach(r -> {
          var c = new cv.inps.rh.shared.infrastructure.persistence.entity.DefinicaoRemuneracaoEntity();
          c.setPercentagem(r.getPercentagem()); c.setValor(r.getValor()); c.setEstado(Estado.A);
          c.setObs(r.getObs()); c.setUuid(UuidCreator.getTimeOrderedEpoch()); c.setTmId(r.getTmId());
          c.setMoeda(r.getMoeda()); c.setTipo(r.getTipo()); c.setFlgBloquear(r.getFlgBloquear());
          c.setFunId(r.getFunId()); c.setDataInicio(inicioNovo); c.setDataFim(fimNovo);
          novasRem.add(definicaoRemuneracaoEntityRepository.save(c));
        });
    funcionarioRules.getPagamentosDescontosAssociados(tiprelAtual.getId()).stream()
        .filter(p -> p.getEstado() == Estado.A && java.util.Objects.equals(p.getDataFim(), fimCessacao))
        .forEach(p -> {
          var c = new cv.inps.rh.shared.infrastructure.persistence.entity.DefPagamentoEntity();
          c.setPercentagem(p.getPercentagem()); c.setValor(p.getValor()); c.setEstado(Estado.A);
          c.setObs(p.getObs()); c.setUuid(UuidCreator.getTimeOrderedEpoch()); c.setTmId(p.getTmId());
          c.setMoeda(p.getMoeda()); c.setTipo(p.getTipo()); c.setFlgBloquear(p.getFlgBloquear());
          c.setNib(p.getNib()); c.setNif(p.getNif()); c.setNmEntidade(p.getNmEntidade());
          c.setRhbId(p.getRhbId()); c.setEntId(p.getEntId());
          c.setFunId(p.getFunId()); c.setDataInicio(inicioNovo); c.setDataFim(fimNovo);
          novosPag.add(defPagamentoEntityRepository.save(c));
        });
    var assoc = new java.util.ArrayList<TipoRelRemPagEntity>();
    novasRem.forEach(r -> { var x = new TipoRelRemPagEntity(); x.setTiprelId(novoTiprel); x.setRemId(r); assoc.add(x); });
    novosPag.forEach(p -> { var x = new TipoRelRemPagEntity(); x.setTiprelId(novoTiprel); x.setPagId(p); assoc.add(x); });
    tipoRelRemPagEntityRepository.saveAll(assoc);
  }

  /**
   * Rejeição (validar=NAO): rollback ao estado pré-registo. O registo (maker) fechou o tiprel anterior
   * e criou este novo pendente; ao rejeitar, reabre o anterior, descarta o novo e repõe o ESTADO do
   * colaborador conforme a situação que estava vigente. Só se aplica quando este tiprel era pendente.
   */
  private void rollbackRejeicao(FuncionarioEntity funcionario, TiposRelacionamentoEntity tiprelAtual,
      boolean tiprelEraPendente) {
    var anterior = tiprelAtual.getTiprelId();
    boolean fechadoPeloRegisto = tiprelEraPendente && anterior != null
        && Integer.valueOf(0).equals(anterior.getEstActAdm());
    if (!fechadoPeloRegisto) return;

    anterior.setEstActAdm(1);
    anterior.setDataFim(null);
    tiposRelacionamentoEntityRepository.save(anterior);
    tiprelAtual.setEstActAdm(0);

    var situacaoAnterior = anterior.getSituacLaboralId();
    var paramAnterior = (situacaoAnterior != null) ? situacaoAnterior.getSituacaoLaboralId() : null;
    funcionario.setEstado(cessaContrato(paramAnterior) ? Estado.I : Estado.A);
  }

  /** Get-or-create de uma validação pendente UPDATE/ESTADO_COLABORADOR, persistida (id/uuid) para o audit. */
  private ValidacaoEntity garantirValidacaoPendente(FuncionarioEntity funcionario, TiposRelacionamentoEntity tiprel,
      SituacaoLaboralEntity situacao) {
    var existente = funcionarioRules
        .getValidacaoPendente(funcionario.getUuid(), TipoAcao.UPDATE, Referencia.ESTADO_COLABORADOR)
        .orElse(null);
    if (existente != null) return existente;

    var nova = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.UPDATE.name(), Referencia.ESTADO_COLABORADOR.name(), Estado.P);
    nova.setFunId(funcionario);
    nova.setTiprelId(tiprel);
    nova.setReferenciaUuid(situacao != null ? situacao.getUuid() : null);
    funcionario.getValidacoes().add(nova);
    funcionarioEntityRepository.saveAndFlush(funcionario); // persiste a validação -> id/uuid
    return nova;
  }

  /** Grava a situação e congela o detalhe de alterações contra o estado anterior ao payload. */
  private void salvarSituacao(ValidacaoEntity validacao, SituacaoLaboralEntity situacao,
      cv.inps.rh.shared.application.detalhe.DetalheAlteracoes.Estado antesDetalhe) {
    situacaoLaboralEntityRepository.save(situacao);
    congelarDetalhe(validacao, antesDetalhe, situacao);
  }

  /** Congela o diff da situacao laboral em RH_T_VALIDACAO_DETALHE (uma linha por campo alterado). */
  void congelarDetalhe(ValidacaoEntity validacao,
      cv.inps.rh.shared.application.detalhe.DetalheAlteracoes.Estado antesDetalhe,
      SituacaoLaboralEntity situacao) {
    var campos = dossierCampos.situacaoLaboral();
    detalheAlteracoes.congelar(validacao,
        cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_SITUACAO_LABORAL,
        campos, antesDetalhe, detalheAlteracoes.capturar(campos, situacao));
  }

  /** Cria RH_T_AUSENCIA quando a situação tem flg_ausencia=1 (ex.: Licença S/Vencimento). Idempotente. */
  private void criarAusenciaSeAplicavel(FuncionarioEntity funcionario, ParamSituacaoEntity param,
      SituacaoLaboralEntity situacao, LocalDate dataInicio, LocalDate dataFim) {
    if (!Integer.valueOf(1).equals(param.getFlgAusencia())) return;
    if (situacao.getId() != null
        && !ausenciaEntityRepository.findAllByReferenciaNameAndReferenciaId(REFERENTE_SITUACAO, situacao.getId()).isEmpty()) {
      return; // já existe ausência para esta situação (reenvio/re-registo)
    }
    var ausencia = new AusenciaEntity();
    ausencia.setUuid(UuidCreator.getTimeOrdered());
    ausencia.setFunId(funcionario);
    ausencia.setParamSitId(param);
    ausencia.setDataInicio(dataInicio);
    ausencia.setDataFim(dataFim);
    ausencia.setReferenciaName(REFERENTE_SITUACAO);
    ausencia.setReferenciaId(situacao.getId());
    ausencia.setEstado(Estado.P);
    ausenciaEntityRepository.save(ausencia);
  }

  /**
   * A relação laboral foi aberta pelo registo desta situação (ramo "processado"): o registo fechou a
   * relação anterior (DATA_FIM = início - 1, EST_ACT_ADM = 0) e criou esta, só para a situação nova.
   * No ramo "não processado" a situação foi editada no próprio registo e a relação é a de antes.
   */
  boolean eNovaRelacaoDaSituacao(TiposRelacionamentoEntity tiprel, SituacaoLaboralEntity situacao) {
    return tiprel != null && situacao != null
        && tiprel.getSituacLaboralId() != null && Objects.equals(tiprel.getSituacLaboralId().getId(), situacao.getId())
        && REFERENTE_SITUACAO.equals(tiprel.getReferente())
        && "MUDANCA_SITUACAO_LABORAL".equals(tiprel.getTipoSituacao())
        && tiprel.getTiprelId() != null
        && Integer.valueOf(0).equals(tiprel.getTiprelId().getEstActAdm())
        && !tiposRelacionamentoEntityRepository
            .existsBySituacLaboralId_IdAndIdNotAndEstadoNot(situacao.getId(), tiprel.getId(), Estado.E);
  }

  /**
   * As datas da situação (Licença S/Vencimento) mandam: a ausência criada no registo acompanha-as e, se
   * a relação foi aberta por esta situação, também o início dela e o fim da relação anterior.
   */
  void sincronizarDatasDaSituacao(SituacaoLaboralEntity situacao, TiposRelacionamentoEntity tiprel) {
    if (situacao == null || situacao.getId() == null) return;
    ausenciaEntityRepository.findAllByReferenciaNameAndReferenciaId(REFERENTE_SITUACAO, situacao.getId()).stream()
        .filter(a -> a.getEstado() != Estado.E)
        .forEach(a -> {
          a.setDataInicio(situacao.getDataInicio());
          a.setDataFim(situacao.getDataFim());
          ausenciaEntityRepository.save(a);
        });
    if (eNovaRelacaoDaSituacao(tiprel, situacao) && situacao.getDataInicio() != null) {
      tiprel.setDataInicio(situacao.getDataInicio());
      tiposRelacionamentoEntityRepository.save(tiprel);
      var anterior = tiprel.getTiprelId();
      anterior.setDataFim(situacao.getDataInicio().minusDays(1));
      tiposRelacionamentoEntityRepository.save(anterior);
    }
  }

  /** Copia as entradas RH_T_TIPREL_REM_PAG do tiprel de origem para o de destino (mesmos rem/pag). */
  private void copiarRemPag(TiposRelacionamentoEntity origem, TiposRelacionamentoEntity destino) {
    var novas = tipoRelRemPagEntityRepository.findByTiprelId_Id(origem.getId()).stream().map(e -> {
      var nova = new TipoRelRemPagEntity();
      nova.setTiprelId(destino);
      nova.setRemId(e.getRemId());
      nova.setPagId(e.getPagId());
      return nova;
    }).toList();
    tipoRelRemPagEntityRepository.saveAll(novas);
  }

  private int flgProcessaDe(ParamSituacaoEntity param) {
    return Integer.valueOf(1).equals(param.getFlgRemuneracao()) ? 1 : 0;
  }

  private Estado estadoDoFuncionarioPara(ParamSituacaoEntity param, FuncionarioEntity funcionario) {
    var flg = param != null ? param.getFlgEstadoContrato() : null;
    if (ESTADO_CONTRATO_CESSADO.equalsIgnoreCase(flg)) return Estado.I;
    if (ESTADO_CONTRATO_ATIVO.equalsIgnoreCase(flg)) return Estado.A;
    // Suspenso (S) e situações de ausência (ex.: Licença) não alteram o estado do colaborador.
    return funcionario.getEstado();
  }

  /** Situação cujo estado de contrato (FLG_ESTADO_CONTRATO) é 'C' (Cessado) — cessa o vínculo. */
  private boolean cessaContrato(ParamSituacaoEntity param) {
    return param != null && ESTADO_CONTRATO_CESSADO.equalsIgnoreCase(param.getFlgEstadoContrato());
  }

  /**
   * Situação cujo estado de contrato (FLG_ESTADO_CONTRATO) é 'A' (Ativo) — (re)ativa o vínculo.
   * Uma ausência (flg_ausencia=1, ex.: Licença S/Vencimento) também tem contrato ativo, mas não reativa:
   * regista-se sobre um colaborador ativo e não pode reabrir as remunerações e descontos fechados.
   */
  private boolean ativaContrato(ParamSituacaoEntity param) {
    return param != null && ESTADO_CONTRATO_ATIVO.equalsIgnoreCase(param.getFlgEstadoContrato())
        && !Integer.valueOf(1).equals(param.getFlgAusencia());
  }

  /**
   * Repõe na situação (editada in place pelo registo) os valores "antes" congelados em
   * RH_T_VALIDACAO_DETALHE. Só há linhas para os campos alterados; os restantes já estão iguais.
   */
  boolean reporSituacaoAnterior(SituacaoLaboralEntity situacao, ValidacaoEntity validacao) {
    if (situacao == null || validacao == null || validacao.getUuid() == null) return false;
    var detalhes = validacaoDetalheEntityRepository.findByValidacaoId_UuidIn(List.of(validacao.getUuid()));
    // Sem "antes" congelado (validações anteriores ao detalhe) não há como repor: mantém-se o
    // comportamento antigo (situação pedida fica I) — nunca activar a situação rejeitada.
    if (detalhes.isEmpty()) return false;
    for (var d : detalhes) {
      if (d.getCampo() == null) continue;
      switch (d.getCampo()) {
        case "situacaoLaboralId" -> situacao.setSituacaoLaboralId(d.getValorAnteriorId() == null ? null
            : paramSitLaboralEntityRepository.getReferenceById(d.getValorAnteriorId()));
        case "motivoSitLabId" -> situacao.setMotivoSitLabId(d.getValorAnteriorId() == null ? null
            : paramSituacaoDetalheEntityRepository.getReferenceById(d.getValorAnteriorId()));
        case "dataInicio" -> {
          var data = DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(d.getValorAnterior()));
          if (data != null) situacao.setDataInicio(data);
        }
        case "dataFim" -> situacao.setDataFim(
            DateFormatter.stringToLocalDate(ValidationUtil.trimToNull(d.getValorAnterior())));
        case "obs" -> situacao.setObs(ValidationUtil.trimToNull(d.getValorAnterior()));
        default -> { }
      }
    }
    return true;
  }

  private boolean mudouSituacaoOuMotivo(SituacaoLaboralEntity situacaoAtual, AlterarSituacaoLaboralRequest dto) {
    Long sitAtualId = (situacaoAtual != null && situacaoAtual.getSituacaoLaboralId() != null)
        ? situacaoAtual.getSituacaoLaboralId().getId() : null;
    Long motAtualId = (situacaoAtual != null && situacaoAtual.getMotivoSitLabId() != null)
        ? situacaoAtual.getMotivoSitLabId().getId() : null;
    return !Objects.equals(sitAtualId, dto.getSituacaoLaboralId()) || !Objects.equals(motAtualId, dto.getMotivoId());
  }

  // ------------------------------------------------------------------------------------------------
  // Guards do maker
  // ------------------------------------------------------------------------------------------------

  /** Combo Inativar/Ativar (2 opções): não cessar quem já está inativo, nem ativar quem já está ativo. */
  private void guardComboInativarAtivar(boolean estaPorCorrigir, ParamSituacaoEntity param, FuncionarioEntity funcionario) {
    if (estaPorCorrigir) return; // o reenvio de correção repõe o mesmo estado
    if (cessaContrato(param) && funcionario.getEstado() == Estado.I) {
      throw IgrpResponseStatusException.badRequest("O colaborador já está inativo; não é necessária esta ação.");
    }
    if (ativaContrato(param) && funcionario.getEstado() == Estado.A) {
      throw IgrpResponseStatusException.badRequest("O colaborador já está ativo; não é necessária esta ação.");
    }
  }

  /** Situações de ausência (flg_ausencia=1, ex.: Licença S/Vencimento) exigem data fim (período). */
  private void guardDataFimObrigatoriaEmAusencia(ParamSituacaoEntity param, AlterarSituacaoLaboralRequest dto) {
    if (Integer.valueOf(1).equals(param.getFlgAusencia()) && ValidationUtil.trimToNull(dto.getDataFim()) == null) {
      throw IgrpResponseStatusException.badRequest(
          "A data fim é obrigatória para situações de ausência (ex.: Licença Sem Vencimento).");
    }
  }

  /**
   * QA 27/11 (B26): na cessação a Data Fim é a data da cessação (fecha tiprel, contrato, histórico e def).
   * Sem ela o pedido era aceite e o SIM rebentava com NullPointerException (500).
   */
  private void guardDataFimObrigatoriaEmCessacao(ParamSituacaoEntity param, AlterarSituacaoLaboralRequest dto) {
    if (cessaContrato(param) && ValidationUtil.trimToNull(dto.getDataFim()) == null) {
      throw IgrpResponseStatusException.badRequest("A data fim (data da cessação) é obrigatória para cessar o colaborador.");
    }
  }
}
