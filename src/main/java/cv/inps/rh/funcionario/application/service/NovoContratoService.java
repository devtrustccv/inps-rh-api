package cv.inps.rh.funcionario.application.service;

import cv.inps.rh.funcionario.application.commands.NovoContratoCommand;
import cv.inps.rh.funcionario.application.dto.DadosContratuaisReqDTO;
import cv.inps.rh.funcionario.application.dto.DadosContratuaisRespDTO;
import cv.inps.rh.funcionario.application.rules.ColaboradorValidationRules;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.service.helper.TipoMovimentoHelper;
import cv.inps.rh.funcionario.application.service.helper.TipoRelRemPagHelper;
import cv.inps.rh.funcionario.infrastructure.mappers.*;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.constants.custom.TipoSalarioVinculo;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.ValidationUtil;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class NovoContratoService {

  private final ContratoMapper contratoMapper;
  private final FuncionarioEntityRepository funcionarioEntityRepository;

  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final CarreiraMapper carreiraMapper;
  private final MobilidadeMapper mobilidadeMapper;
  private final RegimeTrabalhoMapper regimeTrabalhoMapper;
  private final DefinicaoRemuneracaoMapper definicaoRemuneracaoMapper;
  private final DefPagamentoMapper defPagamentoMapper;
  private final ParamSituacaoEntityRepository paramSitLaboralEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final ValidacaoEntityRepository validacaoEntityRepository;

  private final TipoMovimentoHelper tipoMovimentoHelper;

  private final ValidarDadosContratuaisService validarDadosContratuaisService;
  private final TipoRelRemPagHelper tipoRelRemPagHelper;
  private final EntityManager entityManager;

  private final ContratoHistoricoWriteService contratoHistoricoWriteService;
  private final ColaboradorValidationRules colaboradorValidationRules;
  private final ContratoEntityRepository contratoEntityRepository;
  private final AlertaEntityRepository alertaEntityRepository;
  private final CarreiraEntityRepository carreiraEntityRepository;

  // TIPO_SITUACAO/OBS gravados (o descritivo "Continuidade" no ecrã é só tradução do domínio):
  // INICIO no 1º registo do colaborador, NOVO_CONTRATO nos seguintes.
  private static final String TIPO_INICIO = "INICIO";
  private static final String TIPO_NOVO_CONTRATO = "NOVO_CONTRATO";


  @Transactional
  public DadosContratuaisRespDTO registrar(NovoContratoCommand command) {

    var dto = command.getNovocontrato();
    var idFunc = IdentificadorUnico.from(command.getIdFuncionario());
    var dadosContratuais = dto.getDadosContratuais();

    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(idFunc.valor());

    // D1 (DOSSIÊ, Novo Contrato): a data de início não pode ser futura ("não maior que sysdate").
    validarDadosContratuaisService.validar(dadosContratuais,
        ValidarDadosContratuaisService.RegraDataInicio.NAO_FUTURA);

    var paramVinculo = entityManager.find(ParamVinculoEntity.class,
        dadosContratuais.getTipoVinculoLaboralId());

    if (funcionarioRules.temValidacaoPendente(funcionario.getUuid(), TipoAcao.INSERT,
        Referencia.CONTRATO)) {
      throw IgrpResponseStatusException.badRequest(
          "funcionario possui validacao de contrato pendente");
    }
    funcionarioRules.garantirSemAcaoLaboralPendente(funcionario.getUuid(), Referencia.CONTRATO); // grupo relação laboral (QA 27/11)

    // D2 (DOSSIÊ, Novo Contrato): "o botão Novo Contrato só deve ficar visível caso NÃO exista um
    // contrato ativo". Enforçado no backend via query: um contrato em vigor (estado A e ainda dentro
    // do prazo) bloqueia o novo — a alteração de um contrato em vigor faz-se pela Renovação.
    // Só o ESTADO conta (questão das datas fica em aberto): bloqueia se existir um contrato Ativo.
    if (contratoEntityRepository.existsByFunIdAndEstado(funcionario, Estado.A)) {
      throw IgrpResponseStatusException.badRequest(
          "O funcionário já possui um contrato ativo. Desative o contrato atual (ou use a Renovação de Contrato, num contrato a termo) antes de registar um novo.");
    }

    // Conversão via "Processar" (JOB Alerta): quando o Novo Contrato é aberto a partir de um alerta de
    // CONVERSAO_CONTRATO, marca-se o alerta como tratado (sai da grelha "por tratar"). NO-OP para um Novo
    // Contrato normal (alertaId nulo). O fecho definitivo (estado='I') faz-se na validação positiva.
    marcarAlertaConversaoTratado(dto.getAlertaId());

    boolean isPrimeiroContrato = funcionario.getContratos().isEmpty();

    // 1º contrato do colaborador → INICIO em todas as tabelas; nos seguintes → NOVO_CONTRATO.
    var tipoSituacao = isPrimeiroContrato ? TIPO_INICIO : TIPO_NOVO_CONTRATO;
    // Carreira: INICIO se é a PRIMEIRA carreira do colaborador, mesmo que o contrato não seja o 1º
    // (ex.: começou com um vínculo sem carreira). Calculado antes de qualquer alteração.
    var tipoCarreira = carreiraEntityRepository.existsByContrVinculoIdFunId(funcionario)
        ? TIPO_NOVO_CONTRATO : TIPO_INICIO;

    // Sem vínculo ativo (est_act_adm=1) — ex.: o contrato atual foi DESATIVADO pelo toggle de estado.
    // Nesse caso NÃO há tiprel anterior para fechar: cria-se um contrato fresco (como no 1º contrato),
    // mas com TIPO_SITUACAO=NOVO_CONTRATO (já houve contratos antes). Usa-se a variante nullable para
    // não rebentar (getTipoRelacionamentoAtual lança quando não há atual).
    var tipoRelacionamentoAtual = isPrimeiroContrato ? null
        : funcionarioRules.getTipoRelacionamentoAtualOrNull(funcionario.getUuid());

    if (isPrimeiroContrato || tipoRelacionamentoAtual == null) {
      return primeiroContrato(funcionario, dadosContratuais, tipoSituacao, tipoCarreira);
    }
    // SEM guard I/E aqui (ao contrario dos restantes fluxos do dossie): o alvo nao e um registo que se
    // esteja a editar, e o vinculo ANTERIOR que a linha seguinte vai ARQUIVAR. Desactivar um contrato
    // poe o tiprel em I (AlterarEstadoContratoService.aplicarEstado), pelo que um guard aqui impediria
    // dar um contrato novo a quem tem o anterior desactivado — que e precisamente o caso de uso.
    // Fecha o tiprel anterior (DOSSIÊ, Novo Contrato 2.5): est_act_adm=0 e DATA_FIM = data de início
    // do NOVO registo MENOS 1 dia. Regra do analista: o relacionamento que fecha termina em inicio-1,
    // para os períodos ficarem contíguos com o novo (que abre em inicio) sem sobreposição de 1 dia.
    // Antes usava contratoAtual.getDataFim(), que podia ser null (contrato sem termo) e deixava o
    // tiprel anterior por fechar.
    // EST_ACT_ADM (último vínculo) NÃO muda no registo: o anterior continua a ser o último até a
    // validação positiva (ValidarContratoService) — assim um processamento feito enquanto o novo está
    // pendente processa o contrato em vigor e não o pendente. A rejeição não precisa de o repor.
    tipoRelacionamentoAtual.setDataFim(dadosContratuais.getDataInicio().minusDays(1));

    var contratoAtual = tipoRelacionamentoAtual.getContrVinculoId();
    contratoAtual.setEstado(Estado.I);

    var contratoNovo = contratoMapper.toContrato(dadosContratuais, Estado.P);
    contratoNovo.setFunId(funcionario);
    // Contrato NÃO-primeiro: TIPO_SITUACAO = NOVO_CONTRATO (o 1º usa INICIO, em primeiroContrato()).
    contratoNovo.setTipoSituacao(TIPO_NOVO_CONTRATO);
    // Regra (analista): a VERSAO do CONTRATO_VINCULO e SEMPRE 1 num novo contrato.
    // A renovacao NAO incrementa aqui — o incremento de versao (e a cadeia de contratos) vive no
    // HISTORICO (RH_T_CONTRATO_HISTORICO). A ligacao ao vinculo anterior fica no tiprel.
    contratoNovo.setVersao(1);
    funcionario.getContratos().add(contratoNovo);

    //**************** INI verifica se mudou carreira e tambem se foi escolhido carreira***********/
    CarreiraEntity carreira = null;
    if (Objects.equals(1, paramVinculo.getFlgCarreira()) && dadosContratuais.getCarreiraId() != null) {

      // Cria SEMPRE a carreira escolhida no formulário. Antes só era criada se o tiprel anterior já tivesse
      // carreira — um contrato anterior sem carreira (ou vínculo diferente) perdia carreira e escalão.
      // mudaCarreiraOuManter fecha a anterior (DATA_FIM = início - 1) só quando ela existe.
      CarreiraEntity atual = tipoRelacionamentoAtual.getCarreiraId();
      carreira = mudaCarreiraOuManter(atual, dadosContratuais, tipoCarreira);
      carreira.setContrVinculoId(contratoNovo);
      contratoNovo.getCarreiras().add(carreira);

    }

    //**************** FIM verifica se mudou carreira e tambem se foi escolhido carreira***********/

    var mobilidade = mudaMobilidadeOuManter(tipoRelacionamentoAtual.getMobId(), dadosContratuais,
        funcionario);

    // Regime: só cria novo se houver alteração ou não existir regime activo; senão reutiliza (caso de teste).
    var regime = mudaRegimeOuManter(tipoRelacionamentoAtual.getRegimeId(), dadosContratuais, funcionario);

    var paramSituacaoLaboral = ValidationUtil.ref(entityManager, ParamSituacaoEntity.class, dadosContratuais.getSituacaoLaboralId());


    var situacaoLaboral = dadosContratuaisMapper.toSituacaoLaboral(dadosContratuais, paramSituacaoLaboral, Estado.P,
        "NOVO_CONTRATO", "NOVO_CONTRATO");
    situacaoLaboral.setContrVinculoId(contratoNovo);
    contratoNovo.setSituacoesLaborais(new ArrayList<>(List.of(situacaoLaboral)));

    var tiposRelacionamentoNovo = dadosContratuaisMapper.toRelacionamento(dadosContratuais, Estado.P);
    tiposRelacionamentoNovo.setFunId(funcionario);
    tiposRelacionamentoNovo.setTipoSituacao(TIPO_NOVO_CONTRATO);
    // DOSSIÊ, Novo Contrato: REFERENTE = 'NOVO_CONTRATO' (o toRelacionamento põe 'REGISTO_COLABORADOR').
    tiposRelacionamentoNovo.setReferente(TIPO_NOVO_CONTRATO);
    // Caso de uso 1.2: TIPREL_ID = id do tipo de relacionamento anterior.
    tiposRelacionamentoNovo.setTiprelId(tipoRelacionamentoAtual);
    tiposRelacionamentoNovo.setContrVinculoId(contratoNovo);
    tiposRelacionamentoNovo.setCarreiraId(carreira);
    // Melhoria 2.1: vínculo sem carreira + SIM_PCCS → escalão gravado no tiprel + salário do escalão.
    colaboradorValidationRules.aplicarEscalaoTiprelSemCarreira(
        tiposRelacionamentoNovo, carreira, paramVinculo, dadosContratuais.getEscalaoReferenciaId());
    tiposRelacionamentoNovo.setRegimeId(regime);
    tiposRelacionamentoNovo.setMobId(mobilidade);
    // FLG_PROCESSA: todo o INSERT em RH_T_TIPOS_RELACIONAMENTO nasce com 1 (regra da analista). Não
    // confundir com EST_ACT_ADM, que diz se o vínculo é o último.
    tiposRelacionamentoNovo.setFlgProcessa(1);
    // Pendente: só passa a último vínculo (EST_ACT_ADM=1) na validação positiva.
    tiposRelacionamentoNovo.setEstActAdm(0);
    tiposRelacionamentoNovo.setSituacLaboralId(situacaoLaboral);
    funcionario.getTiposrelacionamentos().add(tiposRelacionamentoNovo);

    var valid = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.INSERT.name(), Referencia.CONTRATO.name(), Estado.P);
    valid.setFunId(funcionario);
    valid.setTiprelId(tiposRelacionamentoNovo);
    valid.setReferenciaUuid(contratoNovo.getUuid());
    funcionario.getValidacoes().add(valid);

    // verifica se vinculo tem salario
    if (TipoSalarioVinculo.temSalario(paramVinculo.getFlgSalario())) {
      /******************** INI RENUMERACOES ********************************/
      colaboradorValidationRules.validarSubsidiosDuplicados(dadosContratuais.getSubsidios());

      if (!CollectionUtils.isEmpty(dadosContratuais.getSubsidios())) {
        var remList = dadosContratuais.getSubsidios().stream()
            .map(s -> {
              // Caso de uso 1.2: DATA_INICIO/FIM = do novo contrato; OBS = NOVO_CONTRATO.
              var r = definicaoRemuneracaoMapper.toDefinicaoRemuneracao(s, funcionario, Estado.P);
              r.setDataInicio(contratoNovo.getDataInicio());
              r.setDataFim(contratoNovo.getDataFim());
              r.setObs(TIPO_NOVO_CONTRATO);
              return r;
            })
            .collect(Collectors.toList());
        funcionario.setDefinicoesRenumeracoes(remList);
      }

      // NOTA: inactivacao do salario antigo + derivacao do novo (REM do vinculo) foram movidas
      // para a validacao positiva (ValidarContratoService.reconciliarMovimentosDoVinculo).
      // Aqui persistem-se apenas os EXTRAS do utilizador (subsidios do DTO).
      /******************** FIM RENUMERACOES ********************************/

      /******************** INI PAGAMENTOS DESCONTOS ********************************/
      colaboradorValidationRules.validarEncargosDescontosDuplicados(dadosContratuais.getEncargosDescontos());

      if (!CollectionUtils.isEmpty(dadosContratuais.getEncargosDescontos())) {
        var pagList = dadosContratuais.getEncargosDescontos().stream()
            .map(e -> {
              var p = defPagamentoMapper.toDefPagamento(e, funcionario, Estado.P);
              p.setObs(tipoSituacao);
              return p;
            })
            .collect(Collectors.toList());
        funcionario.setDefinicoesPagamentos(pagList);
      }

      // NOTA: inactivacao dos PAG do vinculo antigo + derivacao dos do novo foram movidas
      // para a validacao positiva (ValidarContratoService.reconciliarMovimentosDoVinculo).
    }
    /******************** FIM PAGAMENTOS DESCONTOS ********************************/

    // funcionario esta MANAGED (findByUuidOrThrow na mesma tx) e NAO e novo, logo
    // repository.saveAndFlush faria merge() — criaria COPIAS dos filhos novos
    // (contratoNovo/tiposRelacionamentoNovo) e deixaria os originais transient (id null),
    // rebentando depois em transferir/registrarNovo. entityManager.flush() persiste os
    // filhos novos IN-PLACE via cascade PERSIST, atribuindo ids aos proprios objetos.
    entityManager.flush();

    List<DefinicaoRemuneracaoEntity> novasRems = funcionario.getDefinicoesRenumeracoes() != null
        ? funcionario.getDefinicoesRenumeracoes().stream().filter(r -> r.getEstado() == Estado.P).collect(Collectors.toList())
        : List.of();
    List<DefPagamentoEntity> novosPags = funcionario.getDefinicoesPagamentos() != null
        ? funcionario.getDefinicoesPagamentos().stream().filter(p -> p.getEstado() == Estado.P).collect(Collectors.toList())
        : List.of();
    // So associamos ao tiprel novo os NOVOS pendentes (subsidios/encargos do DTO) — NAO se copiam
    // as ativas do tiprel anterior. O novo contrato defere a inactivacao/derivacao do salario para
    // o validar (ver NOTA acima): copiar o salario antigo aqui deixaria associacao orfa quando o
    // reconciliar o inactivasse. O salario certo (do novo vinculo) e ligado no validar via
    // reconciliar + associarNovos. Assim o ecra de validacao (GetContratoById) ja mostra os
    // subsidios/encargos que o utilizador meteu, sem o salario antigo obsoleto.
    tipoRelRemPagHelper.associarLista(tiposRelacionamentoNovo, novasRems, novosPags);

    contratoHistoricoWriteService.registrarNovo(contratoNovo);

    validacaoEntityRepository.findById(valid.getId())
        .ifPresent(e -> {
          e.setReferenciaId(contratoNovo.getId());
          validacaoEntityRepository.save(e);
        });

    // Só os def vigentes deste tiprel (estado coincide com o do tiprel) — coerente com getById.
    var estadoTiprel = tiposRelacionamentoNovo.getEstado();
    var remuneracoes = funcionarioRules
        .getRemuneracoesAssociados(tiposRelacionamentoNovo.getId())
        .stream().filter(r -> r.getEstado() == estadoTiprel).toList();
    var pagamentos = funcionarioRules
        .getPagamentosDescontosAssociados(tiposRelacionamentoNovo.getId())
        .stream().filter(p -> p.getEstado() == estadoTiprel).toList();

    return dadosContratuaisMapper.dadosContratuaisRespDTO(tiposRelacionamentoNovo, pagamentos, remuneracoes);
  }

  /**
   * Marca o alerta de conversão de origem como tratado (flg_tratamento='S'), para sair da grelha
   * "por tratar". Localiza pelo uuid (convenção externa da app). NO-OP quando o Novo Contrato não veio
   * de um alerta (alertaId nulo/vazio).
   */
  private void marcarAlertaConversaoTratado(java.util.UUID alertaId) {
    if (alertaId == null) return;
    alertaEntityRepository.findByUuid(alertaId).ifPresent(a -> a.setFlgTratamento("S"));
  }

  // D4 (DOSSIÊ, Novo Contrato): num contrato NÃO-primeiro encerram-se SEMPRE os registos ativos
  // (DATA_FIM IS NULL) de carreira/mobilidade/regime — pondo DATA_FIM = data de início do novo
  // contrato — e cria-se um novo registo (NOVO_CONTRATO; a carreira INICIO se for a 1ª do colaborador).
  // Não se reutiliza o do contrato anterior:
  // assim o novo tiprel aponta para entidades PRÓPRIAS, o que mantém a separação e permite a
  // reversão limpa na validação NÃO (reabrir os antigos, inativar os novos).
  private CarreiraEntity mudaCarreiraOuManter(
      CarreiraEntity carreiraAtual,
      DadosContratuaisReqDTO dc,
      String tipoCarreira) {

    if (carreiraAtual != null && carreiraAtual.getDataFim() == null) {
      carreiraAtual.setDataFim(dc.getDataInicio().minusDays(1));
    }
    var nova = carreiraMapper.toCarreira(dc, Estado.P);
    nova.setTipoSituacao(tipoCarreira);
    return nova;
  }

  // Sem mudança de direção/secção/local de trabalho NÃO se cria nova mobilidade: o novo tiprel reutiliza
  // a mobilidade em vigor e só a DATA_FIM é actualizada (na aprovação — ValidarContratoService), para
  // uma rejeição não deixar a mobilidade alterada. Com mudança: encerra a ativa (DATA_FIM = início do
  // novo - 1) e cria uma nova (NOVO_CONTRATO).
  private MobilidadeEntity mudaMobilidadeOuManter(MobilidadeEntity mobilidadeAtual, DadosContratuaisReqDTO dc,
                                                  FuncionarioEntity funcionario) {

    if (mobilidadeAtual != null && mobilidadeMapper.mesmaColocacao(mobilidadeAtual, dc)) {
      return mobilidadeAtual;
    }

    if (mobilidadeAtual != null && mobilidadeAtual.getDataFim() == null) {
      mobilidadeAtual.setDataFim(dc.getDataInicio().minusDays(1));
    }

    MobilidadeEntity nova = mobilidadeMapper.toMobilidade(dc, Estado.P);
    nova.setFunId(funcionario);
    nova.setTipoSituacao(TIPO_NOVO_CONTRATO);
    funcionario.getMobilidades().add(nova);
    return nova;
  }


  // D4: encerra SEMPRE o regime ativo (DATA_FIM = início do novo - 1) e cria um novo (NOVO_CONTRATO).
  private RegimeTrabalhoEntity mudaRegimeOuManter(RegimeTrabalhoEntity regimeAtual, DadosContratuaisReqDTO dc,
                                                  FuncionarioEntity funcionario) {
    if (regimeAtual != null && regimeAtual.getDataFim() == null) {
      regimeAtual.setDataFim(dc.getDataInicio().minusDays(1));
    }
    var nova = regimeTrabalhoMapper.toRegime(dc, Estado.P);
    if (nova != null) {
      nova.setFunId(funcionario);
      nova.setTipoSituacao(TIPO_NOVO_CONTRATO);
      funcionario.getRegimesTrabalhos().add(nova);
    }
    return nova;
  }

  private DadosContratuaisRespDTO primeiroContrato(FuncionarioEntity funcionario, DadosContratuaisReqDTO dadosContratuais,
                                                   String tipoSituacao, String tipoCarreira) {

    var paramVinculo = entityManager.find(ParamVinculoEntity.class,
        dadosContratuais.getTipoVinculoLaboralId());

    var contrato = contratoMapper.toContrato(dadosContratuais, Estado.P);
    contrato.setFunId(funcionario);
    // O contrato tem de pertencer à coleção do funcionário (managed) para ser persistido por cascade
    // (funcionario.contratos = PERSIST). Sem isto, num Novo Contrato de CONTINUIDADE roteado por aqui
    // (ex.: após DESATIVAR → est_act_adm=0), o contrato/carreira ficam só referenciados pelo tiprel
    // (ManyToOne sem cascade) → TransientObjectException no flush. Espelha o ramo não-primeiro (registrar).
    funcionario.getContratos().add(contrato);
    contrato.setTipoSituacao(tipoSituacao);
    contrato.setVersao(1);

    var regime = regimeTrabalhoMapper.toRegime(dadosContratuais, Estado.P);
    if (regime != null) {
      regime.setFunId(funcionario);
      regime.setTipoSituacao(tipoSituacao);
      funcionario.getRegimesTrabalhos().add(regime);
    }

    var mobilidade = mobilidadeMapper.toMobilidade(dadosContratuais, Estado.P);
    if (mobilidade != null) {
      mobilidade.setFunId(funcionario);
      mobilidade.setTipoSituacao(tipoSituacao);
      funcionario.getMobilidades().add(mobilidade);
    }

    CarreiraEntity carreira = null;
    if (Objects.equals(1, paramVinculo.getFlgCarreira()) && dadosContratuais.getCarreiraId() != null) {
      carreira = carreiraMapper.toCarreira(dadosContratuais, Estado.P);
      if (carreira != null) {
        carreira.setTipoSituacao(tipoCarreira);
        carreira.setContrVinculoId(contrato);
        contrato.getCarreiras().add(carreira);
      }
    }

    var paramSituacaoLaboral = ValidationUtil.ref(entityManager, ParamSituacaoEntity.class, dadosContratuais.getSituacaoLaboralId());


    var situacaoLaboral = dadosContratuaisMapper.toSituacaoLaboral(dadosContratuais, paramSituacaoLaboral, Estado.P,
        tipoSituacao, tipoSituacao);
    situacaoLaboral.setContrVinculoId(contrato);
    contrato.setSituacoesLaborais(new ArrayList<>(List.of(situacaoLaboral)));

    var tiposRelacionamento = dadosContratuaisMapper.toRelacionamento(dadosContratuais, Estado.P);
    tiposRelacionamento.setFunId(funcionario);
    tiposRelacionamento.setContrVinculoId(contrato);
    tiposRelacionamento.setTipoSituacao(tipoSituacao);
    tiposRelacionamento.setObs(tipoSituacao);
    tiposRelacionamento.setCarreiraId(carreira);
    // Melhoria 2.1: vínculo sem carreira + SIM_PCCS → escalão gravado no tiprel + salário do escalão.
    colaboradorValidationRules.aplicarEscalaoTiprelSemCarreira(
        tiposRelacionamento, carreira, paramVinculo, dadosContratuais.getEscalaoReferenciaId());
    tiposRelacionamento.setRegimeId(regime);
    tiposRelacionamento.setMobId(mobilidade);
    // FLG_PROCESSA: todo o INSERT em RH_T_TIPOS_RELACIONAMENTO nasce com 1 (regra da analista). Não
    // confundir com EST_ACT_ADM, que diz se o vínculo é o último.
    tiposRelacionamento.setFlgProcessa(1);
    // Pendente: só passa a último vínculo (EST_ACT_ADM=1) na validação positiva.
    tiposRelacionamento.setEstActAdm(0);
    tiposRelacionamento.setSituacLaboralId(situacaoLaboral);
    funcionario.getTiposrelacionamentos().add(tiposRelacionamento);

    var valid = dadosContratuaisMapper.toValidacaoInsert(TipoAcao.INSERT.name(), Referencia.CONTRATO.name(), Estado.P);
    valid.setFunId(funcionario);
    valid.setTiprelId(tiposRelacionamento);
    valid.setReferenciaUuid(contrato.getUuid());
    funcionario.getValidacoes().add(valid);


    // verifica se vinculo tem salario
    if (TipoSalarioVinculo.temSalario(paramVinculo.getFlgSalario())) {
      /******************** INI RENUMERACOES ********************************/
      colaboradorValidationRules.validarSubsidiosDuplicados(dadosContratuais.getSubsidios());

      if (dadosContratuais.getSubsidios() != null && !dadosContratuais.getSubsidios().isEmpty()) {
        var remList = dadosContratuais.getSubsidios().stream()
            .map(s -> {
              var r = definicaoRemuneracaoMapper.toDefinicaoRemuneracao(s, funcionario, Estado.P);
              r.setObs(tipoSituacao);
              return r;
            })
            .collect(Collectors.toList());
        funcionario.setDefinicoesRenumeracoes(remList);
      }

      // NOTA: a derivacao dos movimentos FIXOS do vinculo (REM salario + PAG) foi movida
      // para a validacao positiva (ValidarContratoService.derivarMovimentosDoVinculo).
      // Aqui persistem-se apenas os EXTRAS do utilizador (subsidios/encargos do DTO).
      /******************** FIM RENUMERACOES ********************************/

      /******************** INI PAGAMENTOS DESCONTOS ********************************/
      colaboradorValidationRules.validarEncargosDescontosDuplicados(dadosContratuais.getEncargosDescontos());

      if (dadosContratuais.getEncargosDescontos() != null && !dadosContratuais.getEncargosDescontos().isEmpty()) {
        var pagList = dadosContratuais.getEncargosDescontos().stream()
            .map(e -> {
              var p = defPagamentoMapper.toDefPagamento(e, funcionario, Estado.P);
              p.setObs(tipoSituacao);
              return p;
            })
            .collect(Collectors.toList());
        funcionario.setDefinicoesPagamentos(pagList);
      }
    }


    // ver nota em registrar(): saveAndFlush faria merge() (funcionario nao e novo) e deixaria
    // os filhos novos (contrato/tiposRelacionamento) transient. flush() persiste-os in-place.
    entityManager.flush();

    contratoHistoricoWriteService.registrarNovo(contrato);

    tipoRelRemPagHelper.associarNovos(tiposRelacionamento, funcionario);

    validacaoEntityRepository.findById(valid.getId())
        .ifPresent(e -> {
          e.setReferenciaId(contrato.getId());
          validacaoEntityRepository.save(e);
        });

    // Só os def vigentes deste tiprel (estado coincide com o do tiprel) — coerente com getById.
    var estadoTiprel = tiposRelacionamento.getEstado();
    var remuneracoes = funcionarioRules
        .getRemuneracoesAssociados(tiposRelacionamento.getId())
        .stream().filter(r -> r.getEstado() == estadoTiprel).toList();
    var pagamentos = funcionarioRules
        .getPagamentosDescontosAssociados(tiposRelacionamento.getId())
        .stream().filter(p -> p.getEstado() == estadoTiprel).toList();

    return dadosContratuaisMapper.dadosContratuaisRespDTO(tiposRelacionamento, pagamentos, remuneracoes);

  }
}
