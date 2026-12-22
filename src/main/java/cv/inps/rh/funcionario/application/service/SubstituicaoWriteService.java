package cv.inps.rh.funcionario.application.service;

import cv.inps.rh.funcionario.application.commands.RegistarSubstituicaoCommand;
import cv.inps.rh.funcionario.application.commands.ValidarSubstituicaoCommand;
import cv.inps.rh.funcionario.application.dto.SubstituicaoDTO;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.service.detalhe.DossierCampos;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.infrastructure.persistence.entity.DefinicaoRemuneracaoEntity;
import cv.inps.rh.funcionario.domain.repository.ICalcularSubstituicaoRepository;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.funcionario.infrastructure.mappers.DefinicaoRemuneracaoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamVinculoMovimentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SubstituicaoDetalheEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SubstituicaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TipoMovimentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TipoRelRemPagEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DefinicaoRemuneracaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.FuncionarioEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ParamVinculoMovimentoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ProcessamentoFuncionarioRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.SubstituicaoDetalheEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TipoRelRemPagEntityRepository;
import cv.inps.rh.shared.util.ValidationUtil;
import cv.inps.rh.shared.infrastructure.persistence.repository.SubstituicaoEntityRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubstituicaoWriteService implements EliminacaoRegisto {

  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final SubstituicaoEntityRepository substituicaoEntityRepository;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final FuncionarioRules funcionarioRules;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final ParamVinculoMovimentoEntityRepository paramVinculoMovimentoEntityRepository;
  private final DefinicaoRemuneracaoMapper definicaoRemuneracaoMapper;
  private final DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoEntityRepository;
  private final TipoRelRemPagEntityRepository tipoRelRemPagEntityRepository;
  private final ICalcularSubstituicaoRepository calcularSubstituicaoRepository;
  private final SubstituicaoDetalheEntityRepository substituicaoDetalheEntityRepository;
  private final ProcessamentoFuncionarioRepository processamentoFuncionarioRepository;
  private final cv.inps.rh.shared.application.detalhe.DetalheAlteracoes detalheAlteracoes;
  private final cv.inps.rh.funcionario.application.service.detalhe.DossierCampos dossierCampos;
  private final cv.inps.rh.funcionario.application.service.helper.VencimentoAtivoHelper vencimentoAtivoHelper;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;

  @PersistenceContext
  private EntityManager entityManager;

  /** Caso de uso: mês completo do período conta sempre como 30 dias (Fev 28 / Ago 31 → 30). */
  private static final int DIAS_MES_COMPLETO = 30;
  /** Caso de uso (Substituição): a diferença de um mês só se regista se os dias NESSE MÊS forem
   *  SUPERIORES a 15 (B22, QA 27/11 — antes era o total do período ≥ 15). */
  private static final int LIMIAR_DIAS_DEF = 15;

  private static boolean mesComDireito(int nrDias) {
    return nrDias > LIMIAR_DIAS_DEF;
  }

  @Transactional
  public SuccessResponseDTO registrar(RegistarSubstituicaoCommand command) {

    var dto = command.getSubstituicao();

    if (dto.getColaboradorSubstituido() == null)
      throw IgrpResponseStatusException.badRequest("É obrigatório indicar o colaborador substituído.");

    // Inversão (UX): o dono do dossiê (idFuncionario) é o SUBSTITUTO (quem substitui); o campo
    // colaboradorSubstituido é o SUBSTITUÍDO (quem vai ser substituído).
    var idFuncionarioSubstituto = IdentificadorUnico.from(command.getIdFuncionario()).valor();
    var funcionarioSubstituto = funcionarioEntityRepository.findByUuid(idFuncionarioSubstituto).orElseThrow(
        () -> IgrpResponseStatusException.badRequest("Funcionário substituto não encontrado.")
    );

    var idFuncionarioSubstituido = IdentificadorUnico.from(dto.getColaboradorSubstituido()).valor();
    var funcionarioSubstituido = funcionarioEntityRepository.findByUuid(idFuncionarioSubstituido).orElseThrow(
        () -> IgrpResponseStatusException.badRequest("Funcionário substituído não encontrado.")
    );

    // Guard: não permitir registar nova substituição enquanto o SUBSTITUTO tiver uma pendente de
    // validação (a validação vive no substituto). Evita múltiplas substituições pendentes e obriga
    // a resolver a anterior primeiro.
    if (funcionarioRules.temValidacaoPendente(funcionarioSubstituto.getUuid(), TipoAcao.INSERT, Referencia.SUBSTITUICAO)) {
      throw IgrpResponseStatusException.badRequest(
          "O colaborador substituto já tem uma substituição pendente de validação. "
              + "Valide ou rejeite essa substituição antes de registar uma nova.");
    }

    funcionarioRules.garantirColaboradorAtivoParaMovimentos(funcionarioSubstituto); // B20 (QA 27/11)

    var substitutoTiprel = funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituto.getUuid());
    var substituidoTiprel = funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituido.getUuid());

    // Guard de sobreposição de datas (estados A/P — activas e pendentes de validação): não permitir
    // registar uma substituição que colida no tempo com outra já existente, tanto do lado do
    // SUBSTITUÍDO (a posição já está a ser coberta nesse período) como do SUBSTITUTO (o próprio já
    // está a substituir alguém nesse período). Sobreposição: inicio_existente <= fimNovo AND
    // fim_existente >= inicioNovo.
    validarSobreposicao(funcionarioSubstituto, funcionarioSubstituido, dto.getDataInicio(), dto.getDataFim(), null);

    // Caso de teste / item 50-51: a substituição só segue para VALIDAÇÃO quando existe diferença
    // salarial a favor do substituto (salário do substituto < salário do substituído) E o total de
    // dias é ≥ 15. Sem diferença, ou com menos de 15 dias, não há nada a validar nem a compensar → a
    // substituição fica logo ACTIVA (A). Com diferença (e ≥ 15 dias) fica
    // P e segue para validação, onde a diferença é registada em RH_T_DEF_REMUNERACOES (DOSSIÊ 16/07:
    // "ao validar o registo logo deve fazer um registo em RH_T_DEF_REMUNERACAO") — aqui só se cria a
    // validação pendente.
    // Salário recebido hoje (vencimento ativo em RH_T_DEF_REMUNERACOES), não o gravado no contrato:
    // depois de um aumento ou de um vencimento fechado, o do contrato já não é o que se paga (analista).
    var salarioSubstituto = vencimentoAtivoHelper.vencimentoAtual(substitutoTiprel, "substituto");
    var salarioSubstituido = vencimentoAtivoHelper.vencimentoAtual(substituidoTiprel, "substituído");
    boolean temDiferencaSalarial = salarioSubstituto != null && salarioSubstituido != null
        && salarioSubstituto.compareTo(salarioSubstituido) < 0;

    // Substituição curta (total < 15 dias; mês completo conta 30): não há diferença a processar em
    // RH_T_DEF_REMUNERACOES (mesmo limiar de registarDiferencaDef), logo não há nada a validar — fica
    // logo ACTIVA, sem validação nem DEF; só o detalhe mensal é registado.
    var meses = repartirPorMes(dto.getDataInicio(), dto.getDataFim(), salarioSubstituto, salarioSubstituido);
    // Caso de uso: só vai a validação se existir pelo menos um mês com direito a diferença (> 15 dias).
    boolean vaiParaValidacao = temDiferencaSalarial
        && meses.stream().anyMatch(m -> mesComDireito(m.nrDias()));

    var substituicao = new SubstituicaoEntity();
    substituicao.setSubstitutoTiprelId(substitutoTiprel);
    substituicao.setSubstituidoTiprelId(substituidoTiprel);
    substituicao.setDataInicio(dto.getDataInicio());
    substituicao.setDataFim(dto.getDataFim());
    substituicao.setMotivo(ValidationUtil.trimToNull(dto.getMotivoSubstituicao()));
    substituicao.setObs(ValidationUtil.trimToNull(dto.getObs()));
    substituicao.setUuid(IdentificadorUnico.create().valor());
    substituicao.setEstado(vaiParaValidacao ? Estado.P : Estado.A);
    // Persistir já: o detalhe mensal e a validação abaixo precisam do id da substituição.
    entityManager.persist(substituicao);
    entityManager.flush();

    // DETALHE mensal (RH_T_SUBSTITUICAO_DETALHE) criado NO REGISTO para TODOS os casos (caso de uso:
    // o Caso 1, sem diferença, também tem detalhe). O DEF_REMUNERACOES (diferença processada) só se
    // cria ao validar (SIM), a partir deste detalhe.
    registarDetalheMensal(substituicao, meses, salarioSubstituto, salarioSubstituido);

    if (vaiParaValidacao) {
      // Existe diferença → segue para validação, associada ao SUBSTITUTO (quem regista e recebe a
      // diferença). FUN_ID = substituto; a validação aparece no contexto do substituto.
      var validacao = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.INSERT.name(), Referencia.SUBSTITUICAO.name(), Estado.P);
      validacao.setFunId(funcionarioSubstituto);
      validacao.setTiprelId(substituicao.getSubstitutoTiprelId());
      validacao.setReferenciaId(substituicao.getId());
      validacao.setReferenciaUuid(substituicao.getUuid());
      funcionarioSubstituto.getValidacoes().add(validacao);
      funcionarioEntityRepository.saveAndFlush(funcionarioSubstituto);

      // Detalhe congelado do REGISTO: o "antes" nao existe (null), pelo que todos os campos saem como
      // INICIAL — e a grelha diz "criado com ...", que e a semantica de uma validacao INSERT.
      var camposSub = dossierCampos.substituicao();
      detalheAlteracoes.congelar(validacao, cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_SUBSTITUICAO,
          camposSub, detalheAlteracoes.capturar(camposSub, null),
          detalheAlteracoes.capturar(camposSub, substituicao));
    } else {
      funcionarioEntityRepository.save(funcionarioSubstituto);
    }

    return new SuccessResponseDTO(true, substituicao.getUuid().toString(), "Substituição registada.", List.of());

  }

  @Transactional
  public SuccessResponseDTO validar(ValidarSubstituicaoCommand command) {
    var dto = command.getSubstituicao();

    var idSusbtituicao = IdentificadorUnico.from(command.getSubstituicaoId()).valor();

    if (dto.getColaboradorSubstituido() == null)
      throw IgrpResponseStatusException.badRequest("É obrigatório indicar o colaborador substituído.");

    // Inversão (UX): o dono do dossiê (idFuncionario) é o SUBSTITUTO (quem substitui); o campo
    // colaboradorSubstituido é o SUBSTITUÍDO (quem vai ser substituído).
    var idFuncionarioSubstituto = IdentificadorUnico.from(command.getIdFuncionario()).valor();
    var funcionarioSubstituto = funcionarioEntityRepository.findByUuid(idFuncionarioSubstituto).orElseThrow(
        () -> IgrpResponseStatusException.badRequest("Funcionário substituto não encontrado.")
    );

    var idFuncionarioSubstituido = IdentificadorUnico.from(dto.getColaboradorSubstituido()).valor();
    var funcionarioSubstituido = funcionarioEntityRepository.findByUuid(idFuncionarioSubstituido).orElseThrow(
        () -> IgrpResponseStatusException.badRequest("Funcionário substituído não encontrado.")
    );

    var substituicao = substituicaoEntityRepository.findByUuid(idSusbtituicao).orElseThrow(
        () -> IgrpResponseStatusException.badRequest("Substituição não encontrada.")
    );
    funcionarioRules.garantirEditavel(substituicao.getEstado());
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(substituicao.getUuid(), Referencia.SUBSTITUICAO);

    // CORRIGIR (checker devolve ao maker): substituição pendente P -> C e validação P -> C, SEM aplicar
    // payload. O maker corrige e reenvia por este mesmo endpoint com validar=null (C -> P). Âncora =
    // substituicao.uuid (a validação vive no SUBSTITUTO).
    if (EstadoValidacao.CORRIGIR.equals(dto.getValidar())) {
      if (substituicao.getEstado() != Estado.P
          || funcionarioRules.getValidacaoPendenteByReferenciaUuid(substituicao.getUuid(), TipoAcao.INSERT, Referencia.SUBSTITUICAO).isEmpty()) {
        throw IgrpResponseStatusException.badRequest("Só é possível devolver para correção uma substituição pendente de validação.");
      }
      funcionarioRules.devolverParaCorrecao(substituicao.getUuid(), Estado.P, Referencia.SUBSTITUICAO);
      substituicao.setEstado(Estado.C);
      substituicaoEntityRepository.save(substituicao);
      log.info("[CORRIGIR] SUBSTITUICAO devolvida para correção (substituicao={}).", substituicao.getUuid());
      return new SuccessResponseDTO(true, substituicao.getUuid().toString(),
          "Substituição devolvida para correção.", List.of());
    }
    // Guard: substituição em correção não pode ser validada antes de reenviada pelo maker.
    if (substituicao.getEstado() == Estado.C && dto.getValidar() != null) {
      throw IgrpResponseStatusException.badRequest(
          "Substituição em correção: não pode ser validada. Corrija e reenvie primeiro.");
    }

    // Estado ANTES do payload, para a grelha "Detalhe de alterações". Tem de ser aqui: a edicao
    // abaixo e in place e depois dela o valor anterior ja nao existe na base.
    var camposSub = dossierCampos.substituicao();
    var antesDetalhe = detalheAlteracoes.capturar(camposSub, substituicao);

    substituicao.setDataInicio(dto.getDataInicio());
    substituicao.setDataFim(dto.getDataFim());
    // Motivo também é editável na correção/validação (ponto 1): sem isto, o maker não podia corrigir o
    // motivo e a grelha nunca mostrava a sua alteração.
    substituicao.setMotivo(ValidationUtil.trimToNull(dto.getMotivoSubstituicao()));
    substituicao.setObs(ValidationUtil.trimToNull(dto.getObs()));
    substituicao.setSubstitutoTiprelId(funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituto.getUuid()));
    substituicao.setSubstituidoTiprelId(funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituido.getUuid()));

    // Maker reenvia a correção (C -> P): as edições acima já foram aplicadas; reabre para validação
    // (sem consolidar — isso só na validação SIM). 'validar' é nulo aqui (garantido pelo guard acima).
    if (substituicao.getEstado() == Estado.C) {
      validarSobreposicao(funcionarioSubstituto, funcionarioSubstituido,
          substituicao.getDataInicio(), substituicao.getDataFim(), substituicao.getId());
      substituicao.setEstado(Estado.P);
      var validacaoReaberta = funcionarioRules.reabrirParaValidacao(substituicao.getUuid(), Referencia.SUBSTITUICAO);
      substituicaoEntityRepository.save(substituicao);
      // B14 (QA 26/11): o período pode ter mudado — refaz o detalhe mensal com as datas e os
      // vencimentos atuais, para o validador aprovar os números do período corrigido.
      substituicaoDetalheEntityRepository.deleteAll(substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId()));
      substituicaoDetalheEntityRepository.flush();
      var salSubstituto = vencimentoAtivoHelper.vencimentoAtual(substituicao.getSubstitutoTiprelId(), "substituto");
      var salSubstituido = vencimentoAtivoHelper.vencimentoAtual(substituicao.getSubstituidoTiprelId(), "substituído");
      registarDetalheMensal(substituicao,
          repartirPorMes(substituicao.getDataInicio(), substituicao.getDataFim(), salSubstituto, salSubstituido),
          salSubstituto, salSubstituido);
      // Reenvio de correcao: congelar() funde com o detalhe ja existente, preservando o "antes"
      // ORIGINAL (o ultimo aprovado) em vez do estado pendente que o checker devolveu.
      detalheAlteracoes.congelar(validacaoReaberta,
          cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_SUBSTITUICAO,
          camposSub, antesDetalhe, detalheAlteracoes.capturar(camposSub, substituicao));
      funcionarioEntityRepository.save(funcionarioSubstituto);
      return new SuccessResponseDTO(true, substituicao.getUuid().toString(),
          "Substituição corrigida e reenviada para validação.", List.of());
    }

    if(dto.getValidar()!=null) {
      var estado = dto.getValidar().equals(EstadoValidacao.SIM) ? Estado.A : Estado.I;

      if(estado.equals(Estado.A)){
        // Re-validar sobreposição na aprovação: as datas podem ter sido alteradas no formulário de
        // validação, colidindo agora com outra substituição activa. Exclui o próprio registo.
        validarSobreposicao(funcionarioSubstituto, funcionarioSubstituido,
            substituicao.getDataInicio(), substituicao.getDataFim(), substituicao.getId());

        // A OS de substituição nomeia o SUBSTITUTO ("É indicado o colaborador ... para substituir ..."):
        // é dele (antes ficava no substituído e o PDF regenerado saía com a pessoa errada — QA B15).
        ordemServicoWriteService.criar(
            funcionarioSubstituto,
            substituicao.getSubstitutoTiprelId(),
            dto.getTipoOrdemServico());

        // Caso de uso: o DETALHE mensal foi criado NO REGISTO (estado P). Ao aprovar (SIM) passa a A,
        // e a diferença PROCESSADA (RH_T_DEF_REMUNERACOES + RH_T_TIPREL_REM_PAG) cria-se AGORA a partir
        // desse detalhe (os mesmos números que foram aprovados), com o limiar dos 15 dias e o merge do
        // mês já processado. A rejeição (NAO, abaixo) reverte o detalhe P→I.
        var substitutoTiprel = substituicao.getSubstitutoTiprelId();
        // B16 (QA 26/11): havendo diferença a pagar e o vínculo sem movimento REM_SUBSTITUICAO, a
        // aprovação não pode passar em silêncio (ficava aprovada sem pagamento).
        boolean haDiferencaAPagar = substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId()).stream()
            .anyMatch(dd -> dd.getValorDiferenca() != null && dd.getValorDiferenca().signum() > 0
                && dd.getNrDias() != null && mesComDireito(dd.getNrDias()));
        if (haDiferencaAPagar && tipoMovimentoSubstituicao(substitutoTiprel) == null)
          throw IgrpResponseStatusException.badRequest(
              "O vínculo do substituto não tem o movimento de diferença de substituição (REM_SUBSTITUICAO) parametrizado. "
                  + "Peça ao administrador para o parametrizar antes de aprovar.");
        substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId())
            .stream().filter(dd -> dd.getEstado() == Estado.P)
            .forEach(dd -> dd.setEstado(Estado.A));
        registarDiferencaDef(substituicao, substitutoTiprel, funcionarioSubstituto);
      }

      substituicao.setEstado(estado);

      // Na rejeição (NAO), garantir que eventuais registos pendentes da diferença (detalhe mensal +
      // DEF_REMUNERACOES) ficam I. Na aprovação já foram criados em A acima, logo não há P a mexer.
      if (estado == Estado.I) {
        substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId())
            .stream()
            .filter(d -> d.getEstado() == Estado.P)
            .forEach(d -> d.setEstado(Estado.I));

        var tmSubstituicao = tipoMovimentoSubstituicao(substituicao.getSubstitutoTiprelId());
        if (tmSubstituicao != null) {
          definicaoRemuneracaoEntityRepository
              .findByFunIdAndTmIdAndEstado(funcionarioSubstituto, tmSubstituicao, Estado.P)
              .forEach(r -> r.setEstado(Estado.I));
        }
      }

      // A validação vive no SUBSTITUTO (ver registrar(): setFunId(funcionarioSubstituto)). Procurar
      // pelo substituto — antes procurava pelo substituído e a validação nunca era encontrada,
      // ficando presa em P mesmo após aprovar.
      // B8 (QA 26/11): a validação DESTA substituição (por referência), não "a" pendente do substituto.
      funcionarioRules.getValidacaoPendenteByReferenciaUuid(substituicao.getUuid(), TipoAcao.INSERT, Referencia.SUBSTITUICAO)
          .ifPresent(v -> v.setEstado(estado));

    }


    substituicaoEntityRepository.save(substituicao);
    funcionarioEntityRepository.save(funcionarioSubstituido);

    var mensagem = EstadoValidacao.SIM.equals(dto.getValidar())
        ? "Substituição validada."
        : "Substituição rejeitada.";
    return new SuccessResponseDTO(true, substituicao.getUuid().toString(), mensagem, List.of());
  }

  /**
   * Eliminar substituição (folha de transações: "Permite eliminar uma substituição").
   *
   * <ul>
   *   <li>Pendente (P) ou em correção (C): ainda não foi validada — elimina-se logo (E), com o
   *   detalhe mensal e a validação do registo.</li>
   *   <li>Ativa (A): só enquanto a diferença não entrou em folha, e passa por validação (pedido de
   *   eliminação); a substituição só sai quando o validador aprovar.</li>
   * </ul>
   */
  @Transactional
  public SuccessResponseDTO eliminar(String idFuncionario, String substituicaoId) {
    var substituicao = substituicaoEntityRepository.findByUuid(IdentificadorUnico.from(substituicaoId).valor())
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Substituição não encontrada."));
    var funcionarioUuid = IdentificadorUnico.from(idFuncionario).valor();
    var substituto = substituicao.getSubstitutoTiprelId() != null ? substituicao.getSubstitutoTiprelId().getFunId() : null;
    var substituido = substituicao.getSubstituidoTiprelId() != null ? substituicao.getSubstituidoTiprelId().getFunId() : null;
    // A substituição aparece no dossiê do substituto e no do substituído.
    if ((substituto == null || !funcionarioUuid.equals(substituto.getUuid()))
        && (substituido == null || !funcionarioUuid.equals(substituido.getUuid()))) {
      throw IgrpResponseStatusException.badRequest("A substituição não pertence a este colaborador.");
    }

    if (substituicao.getEstado() == Estado.P || substituicao.getEstado() == Estado.C) {
      substituicao.setEstado(Estado.E);
      substituicaoEntityRepository.save(substituicao);
      eliminarDetalheMensal(substituicao);
      for (var estadoValidacao : List.of(Estado.P, Estado.C)) {
        funcionarioRules.getValidacaoByReferenciaUuid(substituicao.getUuid(), estadoValidacao, TipoAcao.INSERT, Referencia.SUBSTITUICAO)
            .ifPresent(v -> v.setEstado(Estado.E));
      }
      return new SuccessResponseDTO(true, substituicao.getUuid().toString(), "Substituição eliminada.", List.of());
    }

    if (substituicao.getEstado() != Estado.A) {
      throw IgrpResponseStatusException.badRequest("Esta substituição já não está ativa e não pode ser eliminada.");
    }
    garantirNaoProcessada(substituicao);
    eliminacaoValidacaoService.pedir(substituto, substituicao.getSubstitutoTiprelId(), Referencia.SUBSTITUICAO,
        substituicao.getId(), substituicao.getUuid(),
        DossierCampos.T_SUBSTITUICAO, dossierCampos.substituicao(), substituicao);
    return new SuccessResponseDTO(true, substituicao.getUuid().toString(),
        "Pedido de eliminação enviado para validação.", List.of());
  }

  @Override
  public Referencia referencia() {
    return Referencia.SUBSTITUICAO;
  }

  /** Eliminação aprovada pelo validador: a substituição, o detalhe e a diferença em folha passam a E. */
  @Override
  public void aplicarEliminacao(java.util.UUID referenciaUuid) {
    var substituicao = substituicaoEntityRepository.findByUuid(referenciaUuid)
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Substituição não encontrada."));
    if (substituicao.getEstado() != Estado.A) {
      throw IgrpResponseStatusException.badRequest("A substituição já não está ativa.");
    }
    var diferencas = diferencasEmFolha(substituicao);
    garantirNaoProcessada(diferencas);

    substituicao.setEstado(Estado.E);
    substituicaoEntityRepository.save(substituicao);
    eliminarDetalheMensal(substituicao);
    diferencas.forEach(d -> d.setEstado(Estado.E));
    definicaoRemuneracaoEntityRepository.saveAll(diferencas);
  }

  private void eliminarDetalheMensal(SubstituicaoEntity substituicao) {
    var detalhes = substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId());
    detalhes.forEach(d -> d.setEstado(Estado.E));
    substituicaoDetalheEntityRepository.saveAll(detalhes);
  }

  private void garantirNaoProcessada(SubstituicaoEntity substituicao) {
    garantirNaoProcessada(diferencasEmFolha(substituicao));
  }

  private static void garantirNaoProcessada(List<DefinicaoRemuneracaoEntity> diferencas) {
    if (diferencas.stream().anyMatch(d -> d.getDataUltimoProc() != null)) {
      throw IgrpResponseStatusException.badRequest(
          "A diferença desta substituição já foi processada em folha e a substituição não pode ser eliminada.");
    }
  }

  /**
   * Diferenças da substituição em RH_T_DEF_REMUNERACOES (ver registarDiferencaDef). Não há FK para a
   * substituição: identificam-se pelo substituto, pelo movimento REM_SUBSTITUICAO do seu vínculo,
   * pela OBS 'Substituição' e pela data de início dentro do período — único porque o mesmo
   * substituto não pode ter substituições sobrepostas (validarSobreposicao).
   */
  private List<DefinicaoRemuneracaoEntity> diferencasEmFolha(SubstituicaoEntity substituicao) {
    var tiprel = substituicao.getSubstitutoTiprelId();
    var tm = tipoMovimentoSubstituicao(tiprel);
    if (tm == null || tiprel.getFunId() == null || substituicao.getDataInicio() == null || substituicao.getDataFim() == null) {
      return List.of();
    }
    return definicaoRemuneracaoEntityRepository.findByFunIdAndTmIdAndEstado(tiprel.getFunId(), tm, Estado.A)
        .stream()
        .filter(d -> "Substituição".equals(d.getObs()))
        .filter(d -> d.getDataInicio() != null
            && !d.getDataInicio().isBefore(substituicao.getDataInicio())
            && !d.getDataInicio().isAfter(substituicao.getDataFim()))
        .toList();
  }

  /**
   * Regista a diferença salarial da substituição em RH_T_DEF_REMUNERACOES — UM registo por mês do
   * período, com o valor proporcional aos dias, calculado pela regra oficial (proc
   * CALCULAR_SUBSTITUICAO via {@link ICalcularSubstituicaoRepository}), o mesmo cálculo do endpoint
   * de "calcular substituição". Cada registo fica ligado ao tiprel do substituto (RH_T_TIPREL_REM_PAG),
   * OBS='Substituição', estado A (é chamado no validar()/SIM, portanto nasce já ativo). Não faz nada
   * se o vínculo não tiver o Tipo de Movimento REM_SUBSTITUICAO parametrizado (WARN) ou faltarem datas.
   */
  /**
   * Guard de sobreposição temporal. Bloqueia o registo se, no período [inicio, fim], já existir
   * uma substituição (estado A ou P) em que este colaborador seja o SUBSTITUÍDO (a posição já
   * coberta) ou o SUBSTITUTO (já a cobrir outra pessoa). Ignora se faltarem datas.
   */
  private void validarSobreposicao(FuncionarioEntity substituto, FuncionarioEntity substituido,
                                   LocalDate inicio, LocalDate fim, Long excludeId) {
    if (inicio == null || fim == null) {
      return;
    }
    var estados = List.of(Estado.A, Estado.P);

    // Lado do SUBSTITUÍDO: a pessoa que se quer substituir já está a ser substituída por outra
    // pessoa num período que colide. Mensagem nomeia ambos, o período e o estado (activa/pendente).
    substituicaoEntityRepository
        .findBySubstituidoTiprelId_FunId_UuidAndEstadoInAndDataInicioLessThanEqualAndDataFimGreaterThanEqual(
            substituido.getUuid(), estados, fim, inicio)
        .stream()
        .filter(s -> excludeId == null || !excludeId.equals(s.getId()))
        .findFirst()
        .ifPresent(s -> {
          throw IgrpResponseStatusException.badRequest(String.format(
              "Conflito de substituição: %s já está a ser substituído(a) por %s no período de %s a %s "
                  + "(substituição %s). Escolha outras datas ou resolva essa substituição primeiro.",
              nomeDo(substituido), nomeDoTiprel(s.getSubstitutoTiprelId()),
              s.getDataInicio(), s.getDataFim(), estadoFrase(s.getEstado())));
        });

    // Lado do SUBSTITUTO: quem vai substituir já está a substituir outra pessoa num período que colide.
    substituicaoEntityRepository
        .findBySubstitutoTiprelId_FunId_UuidAndEstadoInAndDataInicioLessThanEqualAndDataFimGreaterThanEqual(
            substituto.getUuid(), estados, fim, inicio)
        .stream()
        .filter(s -> excludeId == null || !excludeId.equals(s.getId()))
        .findFirst()
        .ifPresent(s -> {
          throw IgrpResponseStatusException.badRequest(String.format(
              "Conflito de substituição: %s já está a substituir %s no período de %s a %s "
                  + "(substituição %s). Escolha outras datas ou resolva essa substituição primeiro.",
              nomeDo(substituto), nomeDoTiprel(s.getSubstituidoTiprelId()),
              s.getDataInicio(), s.getDataFim(), estadoFrase(s.getEstado())));
        });
  }

  private static String nomeDo(FuncionarioEntity f) {
    return (f != null && f.getNome() != null && !f.getNome().isBlank()) ? f.getNome() : "o colaborador";
  }

  private static String nomeDoTiprel(TiposRelacionamentoEntity t) {
    return (t != null) ? nomeDo(t.getFunId()) : "o colaborador";
  }

  /** Descrição amigável do estado do conflito para a mensagem ao utilizador. */
  private static String estadoFrase(Estado e) {
    if (e == Estado.A) {
      return "já activa";
    }
    if (e == Estado.P) {
      return "pendente de validação";
    }
    return e != null ? e.getDescription() : "";
  }

  /** Reparte o período por mês: datas efetivas no mês, dias (mês completo = 30) e valor a favor do
   *  substituto (proc CALCULAR_SUBSTITUICAO, que escala linear em nrDias). */
  private List<MesSubstituicao> repartirPorMes(LocalDate dataInicio, LocalDate dataFim,
      BigDecimal salarioSubstituto, BigDecimal salarioSubstituido) {
    var meses = new ArrayList<MesSubstituicao>();
    if (dataInicio == null || dataFim == null || dataFim.isBefore(dataInicio)) return meses;
    YearMonth mesAtual = YearMonth.from(dataInicio);
    YearMonth mesFim = YearMonth.from(dataFim);
    while (!mesAtual.isAfter(mesFim)) {
      LocalDate diaInicio = dataInicio.isAfter(mesAtual.atDay(1)) ? dataInicio : mesAtual.atDay(1);
      LocalDate diaFim = dataFim.isBefore(mesAtual.atEndOfMonth()) ? dataFim : mesAtual.atEndOfMonth();
      // Mês INTEIRAMENTE dentro do período conta 30 dias (Fev 28 / Ago 31 → 30); parcial usa dias reais.
      boolean mesCompleto = diaInicio.equals(mesAtual.atDay(1)) && diaFim.equals(mesAtual.atEndOfMonth());
      int nrDias = mesCompleto ? DIAS_MES_COMPLETO : (int) (diaFim.toEpochDay() - diaInicio.toEpochDay() + 1);
      BigDecimal valor = calcularSubstituicaoRepository.calcularValorReceber(nrDias, salarioSubstituto, salarioSubstituido);
      meses.add(new MesSubstituicao(mesAtual, diaInicio, diaFim, nrDias, valor));
      mesAtual = mesAtual.plusMonths(1);
    }
    return meses;
  }

  /**
   * DETALHE mensal (RH_T_SUBSTITUICAO_DETALHE) — criado NO REGISTO, para TODOS os casos (caso de uso:
   * o Caso 1, sem diferença, também tem detalhe). Mês completo conta 30 dias. A diferença mostrada é 0
   * quando não há valor a favor do substituto (substituto ganha ≥). O estado segue a substituição
   * (P se vai a validação; A se não).
   */
  private void registarDetalheMensal(SubstituicaoEntity substituicao, List<MesSubstituicao> meses,
      BigDecimal salarioSubstituto, BigDecimal salarioSubstituido) {
    if (meses.isEmpty()) {
      log.warn("Substituição {}: datas inválidas (inicio={}, fim={}); detalhe não registado.",
          substituicao.getId(), substituicao.getDataInicio(), substituicao.getDataFim());
      return;
    }
    for (var m : meses) {
      BigDecimal diferenca = m.valor() != null && m.valor().signum() > 0 ? m.valor() : BigDecimal.ZERO;
      var detalhe = new SubstituicaoDetalheEntity();
      detalhe.setSubstituicaoId(substituicao);
      detalhe.setMesAno(m.mes().format(DateTimeFormatter.ofPattern("yyyyMM")));
      detalhe.setNrDias(m.nrDias());
      detalhe.setValorDoSubstituto(salarioSubstituto);
      detalhe.setValorDoSubstituido(salarioSubstituido);
      detalhe.setValorDiferenca(diferenca);
      detalhe.setEstado(substituicao.getEstado());
      substituicaoDetalheEntityRepository.save(detalhe);
    }
  }

  /**
   * DEF_REMUNERACOES (+ TIPREL_REM_PAG) da diferença — criado AO VALIDAR (SIM), a partir do DETALHE já
   * gravado no registo (mesmos números que foram aprovados). Só se o TOTAL de dias ≥ 15 (Caso 2 fica
   * sem def). Merge (Caso 4.1/4.2): um mês já processado em folha não gera def próprio — a sua
   * diferença arrasta para o mês seguinte.
   */
  private void registarDiferencaDef(SubstituicaoEntity substituicao, TiposRelacionamentoEntity substitutoTiprel,
      FuncionarioEntity funcionarioSubstituto) {
    var tm = tipoMovimentoSubstituicao(substitutoTiprel);
    if (tm == null) return;

    var detalhes = substituicaoDetalheEntityRepository.findBySubstituicaoId_Id(substituicao.getId())
        .stream()
        .sorted((a, b) -> a.getMesAno().compareTo(b.getMesAno()))
        .toList();


    LocalDate dataInicio = substituicao.getDataInicio();
    LocalDate dataFim = substituicao.getDataFim();
    BigDecimal arrastar = BigDecimal.ZERO;
    for (var d : detalhes) {
      // B22: só os meses com mais de 15 dias de substituição têm direito a diferença.
      if (d.getNrDias() == null || !mesComDireito(d.getNrDias())) continue;
      BigDecimal valorMes = d.getValorDiferenca() != null ? d.getValorDiferenca() : BigDecimal.ZERO;
      YearMonth mes = YearMonth.parse(d.getMesAno(), DateTimeFormatter.ofPattern("yyyyMM"));

      boolean mesJaProcessado = processamentoFuncionarioRepository
          .existsByTiprel_IdAndDataReferenciaDeBetween(substitutoTiprel.getId(), mes.atDay(1), mes.atEndOfMonth());
      if (mesJaProcessado) {
        arrastar = arrastar.add(valorMes); // junta ao mês seguinte
        continue;
      }

      BigDecimal valorDef = valorMes.add(arrastar);
      arrastar = BigDecimal.ZERO;
      if (valorDef.signum() <= 0) continue;

      LocalDate diaInicio = dataInicio.isAfter(mes.atDay(1)) ? dataInicio : mes.atDay(1);
      LocalDate diaFim = dataFim.isBefore(mes.atEndOfMonth()) ? dataFim : mes.atEndOfMonth();

      var defRem = definicaoRemuneracaoMapper.createRenumeracao(
          valorDef, tm, diaInicio, diaFim, funcionarioSubstituto, substitutoTiprel.getMoeda());
      defRem.setObs("Substituição");
      defRem.setEstado(Estado.A);
      definicaoRemuneracaoEntityRepository.save(defRem);

      var link = new TipoRelRemPagEntity();
      link.setTiprelId(substitutoTiprel);
      link.setRemId(defRem);
      tipoRelRemPagEntityRepository.save(link);
    }
  }

  /** Uma fatia mensal da substituição: mês, datas efetivas no mês, dias (30 se completo) e valor
   *  a favor do substituto. */
  private record MesSubstituicao(YearMonth mes, LocalDate diaInicio, LocalDate diaFim, int nrDias, BigDecimal valor) {}

  /**
   * Tipo de Movimento parametrizado no vínculo do substituto para a diferença salarial de
   * substituição (RH_T_PARAM_VINCULO_MOV, TIPO='REM_SUBSTITUICAO', estado A). Devolve null se o
   * tiprel/vínculo não estiver resolvido ou o vínculo não tiver esse movimento parametrizado.
   */
  private TipoMovimentoEntity tipoMovimentoSubstituicao(TiposRelacionamentoEntity substitutoTiprel) {
    Long vinculoId = (substitutoTiprel != null && substitutoTiprel.getContrVinculoId() != null
        && substitutoTiprel.getContrVinculoId().getVinculoId() != null)
        ? substitutoTiprel.getContrVinculoId().getVinculoId().getId() : null;
    if (vinculoId == null) {
      log.warn("Substituição: não foi possível resolver o vínculo do substituto (tiprelId={}); "
          + "diferença salarial NÃO será registada/processada.",
          substitutoTiprel != null ? substitutoTiprel.getId() : null);
      return null;
    }

    var tm = paramVinculoMovimentoEntityRepository
        .findByVinculoId_IdAndTipoAndEstado(vinculoId, "REM_SUBSTITUICAO", Estado.A)
        .stream()
        .map(ParamVinculoMovimentoEntity::getTmId)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);

    if (tm == null) {
      log.warn("Substituição: vínculo {} não tem Tipo de Movimento REM_SUBSTITUICAO (estado A) "
          + "parametrizado em RH_T_PARAM_VINCULO_MOV; diferença salarial NÃO será registada/processada.",
          vinculoId);
    }
    return tm;
  }
}
