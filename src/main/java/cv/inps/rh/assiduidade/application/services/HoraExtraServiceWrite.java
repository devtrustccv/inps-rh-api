package cv.inps.rh.assiduidade.application.services;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.assiduidade.application.commands.EliminarHoraExtraCommand;
import cv.inps.rh.assiduidade.application.commands.MarcarHoraExtraCommand;
import cv.inps.rh.assiduidade.application.commands.ValidarHoraExtraCommand;
import cv.inps.rh.assiduidade.application.dto.HoraExtraDTO;
import cv.inps.rh.assiduidade.application.dto.HoraExtraReqDTO;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.service.helper.TipoMovimentoHelper;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.funcionario.infrastructure.mappers.DocumentoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TableName;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoResposta;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import cv.inps.rh.shared.util.ValidationUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.CallableStatement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class HoraExtraServiceWrite implements EliminacaoRegisto {

  /** RH_ASSIDUIDADE_SINTESE_DIARIA.FORMA — registo criado à mão pelo RH (igual à falta). */
  private static final String FORMA_MANUAL = "MANUAL";

  private static final Logger LOGGER = LoggerFactory.getLogger(HoraExtraServiceWrite.class);

  private final HoraExtraEntityRepository horaExtraRepository;
  private final FuncionarioEntityRepository funcionarioRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final AssiduidadeSinteseDiarioEntityRepository sinteseRepository;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final AssiduidadeParametroEntityRepository assiduidadeParametroRepository;
  private final TipoMovimentoHelper tipoMovimentoHelper;
  private final PedidoEntityRepository pedidoRepository;
  private final DocumentoEntityRepository documentoEntityRepository;
  private final DocumentoMapper documentoMapper;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final JdbcTemplate jdbcTemplate;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;
  private final AssiduidadeCampos assiduidadeCampos;

  @Transactional
  public Map<String, ?> marcarHoraExtra(MarcarHoraExtraCommand command) {

    var req = command.getHoraextrareq();
    if (req == null || req.getHoraExtra() == null || req.getHoraExtra().isEmpty()) {
      throw IgrpResponseStatusException.badRequest("Dados de hora extra ausentes");
    }

    var pedido = new PedidoEntity();
    pedido.setEstado(Estado.P.name());
    pedido.setTipoPedido(Referencia.HORA_EXTRA.name());
    pedido.setUuid(UuidCreator.getTimeOrderedEpoch());
    pedido.setOrigem("RH");
    pedido.setEtapa("VALIDACAO");
    pedido = pedidoRepository.saveAndFlush(pedido);

    Long firstHoraExtraId = null;
    // Colaborador/vínculo associados à validação (o 1.º registo do pedido), como nos outros pedidos.
    cv.inps.rh.shared.infrastructure.persistence.entity.FuncionarioEntity funValidacao = null;
    cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity tiprelValidacao = null;
    String pedidoUuid = pedido.getUuid().toString();
    int totalRegistos = 0;

    for (var dto : req.getHoraExtra()) {

      if (dto.getColaborador() == null)
        throw IgrpResponseStatusException.badRequest("Colaborador obrigatório");

      if (dto.getDataInicio() == null || dto.getDataFim() == null)
        throw IgrpResponseStatusException.badRequest("Intervalo de datas obrigatório");

      if (dto.getDataFim().isBefore(dto.getDataInicio()))
        throw IgrpResponseStatusException.badRequest("Data fim não pode ser anterior à data início");

      if (dto.getHorasDiaria() == null)
        throw IgrpResponseStatusException.badRequest("Horas diárias obrigatórias");
      exigirHorasDiariasValidas(dto.getHorasDiaria());

      var funcionario = funcionarioRepository.findByUuidOrThrow(dto.getColaborador());

      var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
      if (tipoRelAtual == null)
        throw IgrpResponseStatusException.badRequest("Tipo de relacionamento atual do colaborador inválido");

      var sintese = obterOuCriarSintese(funcionario, dto.getDataInicio());

      BigDecimal valorDiario = calcularValorHoraExtra(
          tipoRelAtual.getId(), dto.getDataInicio(), dto.getDataFim(),
          dto.getPercentagemReferente(), dto.getHorasDiaria());

      var he = new HoraExtraEntity();
      he.setPedidoId(pedido);
      he.setTiprelId(tipoRelAtual);
      he.setSinteseDiarioId(sintese);
      he.setDataInicio(dto.getDataInicio());
      he.setDataFim(dto.getDataFim());
      he.setHorasDiarias(dto.getHorasDiaria());
      he.setPercentagemReferente(dto.getPercentagemReferente());
      he.setValorDiario(valorDiario);
      he.setEstado(Estado.P);
      he.setUuid(UuidCreator.getTimeOrderedEpoch());
      he = horaExtraRepository.save(he);
      recalcularHorasExtrasNaSintese(funcionario, he.getDataInicio(), he.getDataFim());

      if (firstHoraExtraId == null) {
        firstHoraExtraId = he.getId();
        funValidacao = funcionario;
        tiprelValidacao = tipoRelAtual;
      }

      if (DocumentoMapper.anexoPreenchidoOuErro(dto.getDocumento())) {
        var doc = documentoMapper.toEntity(
            dto.getDocumento(),
            Estado.P,
            TableName.RH_T_HORA_EXTRA.name(),
            he.getId(),
            he.getUuid(),
            1L,
            funcionario);
        doc.setUuid(UuidCreator.getTimeOrderedEpoch());
        documentoEntityRepository.save(doc);
      }
      totalRegistos++;
    }

    var validacao = dadosContratuaisMapper.toValidacaoInsert(
        TipoAcao.INSERT.name(),
        Referencia.HORA_EXTRA.name(),
        Estado.P);
    validacao.setFunId(funValidacao);
    validacao.setTiprelId(tiprelValidacao);
    validacao.setReferenciaId(pedido.getId());
    validacao.setReferenciaUuid(pedido.getUuid());
    validacaoEntityRepository.save(validacao);

    Map<String, Object> resp = new HashMap<>();
    resp.put("pedidoId", pedido.getId());
    resp.put("pedidoUuid", pedidoUuid);
    resp.put("totalRegistos", totalRegistos);

    return resp;
  }

  /**
   * Valor total do período de hora extra.
   *
   * <p>Apesar do campo se chamar {@code VALOR_DIARIO}, {@code CALCULO_HORA_EXTRA}
   * devolve o somatório do <strong>período inteiro</strong> (package body, linha 2197).
   *
   * <p>Em caso de falha do procedimento cai no cálculo equivalente em Java, com registo
   * em log — antes, qualquer erro no lado Oracle derrubava o pedido do utilizador.
   */
  public BigDecimal calcularValorHoraExtra(
      Long tiprelId, LocalDate dataInicio, LocalDate dataFim,
      String percentagemReferente, Long horasDiaria) {

    try {
      var valor = jdbcTemplate.execute((ConnectionCallback<BigDecimal>) conn -> {
        try (CallableStatement cs = conn.prepareCall(
            "{ ? = call INPSRH.RH_PROCESSAMENTO_SALARIAL_DB.CALCULO_HORA_EXTRA(?, ?, ?, ?, ?) }")) {
          cs.registerOutParameter(1, Types.NUMERIC);
          cs.setLong(2, tiprelId);
          cs.setDate(3, java.sql.Date.valueOf(dataInicio));
          cs.setDate(4, java.sql.Date.valueOf(dataFim));
          cs.setString(5, percentagemReferente != null ? percentagemReferente : "DIAS_UTEIS");
          cs.setLong(6, horasDiaria != null ? horasDiaria : 0);
          cs.execute();
          return cs.getBigDecimal(1);
        }
      });

      if (valor != null && valor.signum() > 0)
        return valor.setScale(2, RoundingMode.HALF_UP);

      LOGGER.warn("CALCULO_HORA_EXTRA devolveu {} para tiprelId={} {} a {} ({}, {}h/dia)"
              + " — a usar cálculo Java.",
          valor, tiprelId, dataInicio, dataFim, percentagemReferente, horasDiaria);

    } catch (Exception e) {
      LOGGER.warn("CALCULO_HORA_EXTRA falhou para tiprelId={} {} a {} — a usar cálculo Java. Causa: {}",
          tiprelId, dataInicio, dataFim, e.getMessage(), e);
    }

    return calcularValorHoraExtraEmJava(tiprelId, dataInicio, dataFim, percentagemReferente, horasDiaria);
  }

  /**
   * Réplica em Java da fórmula de CALCULO_HORA_EXTRA (package body, linhas 2111-2196):
   * percorre os dias do período e, conforme o dia seja útil ou não, aplica a
   * percentagem respectiva sobre o valor à hora.
   */
  private BigDecimal calcularValorHoraExtraEmJava(
      Long tiprelId, LocalDate dataInicio, LocalDate dataFim,
      String percentagemReferente, Long horasDiaria) {

    // Sem fallback, ao contrário da falta: aqui a jornada é o divisor do valor a pagar, e assumir
    // 8h calado poderia pagar a mais. A leitura é a mesma dos outros (estado A e sem data de fim),
    // e é a entidade inteira porque as percentagens abaixo têm de vir da MESMA parametrização.
    var parametro = assiduidadeParametroRepository.findActiveParametro()
        .orElseThrow(() -> IgrpResponseStatusException.badRequest(
            "Parametrização de assiduidade activa não encontrada — não é possível calcular a hora extra"));

    int jornadaMinutos = TimeUtils.hhmmToMinutes(parametro.getDiaria());
    if (jornadaMinutos <= 0)
      throw IgrpResponseStatusException.badRequest("Jornada diária não parametrizada");

    var salario = getSalarioMensal(tiprelId);
    if (salario == null || salario.signum() <= 0) {
      LOGGER.warn("Salário indisponível para tiprelId={} — valor de hora extra fica 0", tiprelId);
      return BigDecimal.ZERO;
    }

    var jornadaHoras = BigDecimal.valueOf(jornadaMinutos)
        .divide(BigDecimal.valueOf(60), 8, RoundingMode.HALF_UP);

    // valor à hora = salário / 30 / jornada diária
    var valorHora = salario
        .divide(BigDecimal.valueOf(30), 8, RoundingMode.HALF_UP)
        .divide(jornadaHoras, 8, RoundingMode.HALF_UP)
        .multiply(BigDecimal.valueOf(horasDiaria != null ? horasDiaria : 0));

    var pctUtil = parametro.getHeValorDutil() != null ? parametro.getHeValorDutil() : BigDecimal.ZERO;
    var pctNaoUtil = parametro.getHeValorDnutil() != null ? parametro.getHeValorDnutil() : BigDecimal.ZERO;

    String modo = percentagemReferente != null ? percentagemReferente : "DIAS_UTEIS";
    var total = BigDecimal.ZERO;

    for (var dia = dataInicio; !dia.isAfter(dataFim); dia = dia.plusDays(1)) {
      // Aproximação: fim-de-semana conta como não útil. Ao contrário de IS_DIA_UTEL,
      // não consulta RH_T_PARAM_FERIADO — um feriado em dia de semana é aqui contado
      // como útil. É o custo de o procedimento estar indisponível; por isso o caminho
      // Oracle é o preferido e a falha fica registada em log.
      boolean util = dia.getDayOfWeek().getValue() <= 5;

      BigDecimal pct = switch (modo) {
        case "DIAS_UTEIS" -> util ? pctUtil : BigDecimal.ZERO;
        case "DIAS_NAO_UTEIS" -> util ? BigDecimal.ZERO : pctNaoUtil;
        default -> util ? pctUtil : pctNaoUtil;
      };

      total = total.add(valorHora.multiply(pct).divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP));
    }

    return total.setScale(2, RoundingMode.HALF_UP);
  }

  private BigDecimal getSalarioMensal(Long tiprelId) {
    try {
      return jdbcTemplate.queryForObject(
          "SELECT salario FROM rh_t_tipos_relacionamento WHERE id = ?", BigDecimal.class, tiprelId);
    } catch (Exception e) {
      LOGGER.error("Não foi possível obter o salário do tiprelId={}: {}", tiprelId, e.getMessage());
      return null;
    }
  }

  @Transactional
  public Map<String, ?> validarHoraExtra(ValidarHoraExtraCommand command) {

    var req = command.getHoraextrareq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados da hora extra ausentes");

    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador do pedido é obrigatório");

    var pedidoUuid = UUID.fromString(command.getPedidoId());
    var pedido = pedidoRepository.findByUuid(pedidoUuid)
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Pedido não encontrado"));

    // Ciclo CORRIGIR, padrão do dossiê ("edita-no-validar", mesmo endpoint):
    //   CORRIGIR      checker devolve: pedido, linhas e validação P -> C, sem aplicar o payload;
    //   validar=null  maker reenvia: aplica os ajustes e reabre C -> P;
    //   SIM/NAO       só sobre um pedido pendente — em C tem de ser reenviado primeiro.
    if (req.getValidar() == EstadoValidacao.CORRIGIR)
      return devolverParaCorrecao(pedido);
    if (req.getValidar() == null) {
      if (!Estado.C.name().equals(pedido.getEstado()))
        throw IgrpResponseStatusException.badRequest("Campo validar é obrigatório");
      return reenviarCorrecao(pedido, req);
    }
    if (Estado.C.name().equals(pedido.getEstado()))
      throw IgrpResponseStatusException.badRequest(
          "Pedido em correção: não pode ser validado. Corrija e reenvie primeiro.");

    var horasExtra = horaExtraRepository.findAllByPedidoId_UuidAndEstado(pedidoUuid, Estado.P);
    if (horasExtra.isEmpty())
      throw IgrpResponseStatusException.badRequest("Pedido já validado ou sem registos pendentes");

    Estado estado = Objects.equals(req.getValidar(), EstadoValidacao.SIM) ? Estado.A : Estado.I;

    // Os anexos da hora extra são gravados por LINHA (referenciaUuid = he.uuid, ver marcarHoraExtra),
    // não pelo pedido. A procura por pedido.uuid nunca casava, e o estado dos anexos ficava em P.
    for (var he : horasExtra) {
      var anexosLinha = documentoEntityRepository
          .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_HORA_EXTRA.name(), he.getUuid());
      if (anexosLinha != null && !anexosLinha.isEmpty()) {
        anexosLinha.forEach(a -> a.setEstado(estado));
        documentoEntityRepository.saveAll(anexosLinha);
      }
    }

    var ajustes = ajustesPorData(req);

    for (var he : horasExtra) {
      he.setEstado(estado);
      horaExtraRepository.save(he);

      var ajuste = ajustes.get(he.getDataInicio());
      if (ajuste != null)
        aplicarAjuste(he, ajuste, estado);

      // Validado ⇒ o procedimento do processamento salarial apanha-a (ESTADO='A', DEF_REM_ID nulo),
      // cria a RH_T_DEF_REMUNERACOES com o VALOR_DIARIO e preenche o DEF_REM_ID — já não é o Java
      // (decisão com o DBA, 11/09, igual à falta). Grava-se DEPOIS dos ajustes: se o checker
      // corrigiu horas ou percentagem, o valor recalculado acima é o que o procedimento vai ler.
      if (estado == Estado.A)
        horaExtraRepository.save(he);

      // SIM com horas ajustadas → síntese com as horas novas; NAO → a hora extra deixa de contar.
      recalcularHorasExtrasNaSintese(he);
    }

    funcionarioRules.getValidacaoPendenteByReferenciaUuid(pedido.getUuid(), TipoAcao.INSERT, Referencia.HORA_EXTRA)
        .ifPresent(v -> {
          v.setEstado(estado);
          validacaoEntityRepository.save(v);
        });

    pedido.setEstado(estado.name());
    // Fecha a etapa nos dois sentidos — antes ficava em VALIDACAO depois de decidida.
    pedido.setEtapa("FINALIZADO");
    pedidoRepository.save(pedido);

    if (estado == Estado.A && !horasExtra.isEmpty()) {
      var tiprel = horasExtra.getFirst().getTiprelId();
      ordemServicoWriteService.criar(tiprel.getFunId(), tiprel, req.getTipoOrdemServico());
    }

    Map<String, Object> resp = new HashMap<>();
    resp.put("pedidoId", pedido.getId());
    resp.put("pedidoUuid", pedido.getUuid());
    resp.put("estado", pedido.getEstado());
    resp.put("totalRegistos", horasExtra.size());

    return resp;
  }

  /** Ajustes do formulário de validação, por dia — os mesmos no despacho e no reenvio. */
  private Map<LocalDate, HoraExtraDTO> ajustesPorData(HoraExtraReqDTO req) {
    Map<LocalDate, HoraExtraDTO> ajustes = new HashMap<>();
    if (req.getHoraExtra() != null) {
      for (HoraExtraDTO dto : req.getHoraExtra()) {
        if (dto.getDataInicio() != null)
          ajustes.put(dto.getDataInicio(), dto);
      }
    }
    return ajustes;
  }

  /**
   * Hora extra de 0 (ou negativa) não tem valor a pagar — gravava-se na mesma. O máximo é 23: as horas
   * vão para RH_ASSIDUIDADE_SINTESE_DIARIA.HORAS_EXTRAS, INTERVAL DAY(0) TO SECOND(0), que só admite 0-23h.
   */
  private static void exigirHorasDiariasValidas(Long horasDiaria) {
    if (horasDiaria <= 0 || horasDiaria > 23)
      throw IgrpResponseStatusException.badRequest(
          "As horas diárias da hora extra têm de estar entre 1 e 23 (recebido: " + horasDiaria + ").");
  }

  /**
   * Ajuste de uma linha (horas, percentagem, anexo) vindo do formulário de validação. O anexo
   * fica no estado indicado: o da decisão no despacho, P no reenvio.
   */
  private void aplicarAjuste(HoraExtraEntity he, HoraExtraDTO ajuste, Estado estado) {
    if (ajuste.getHorasDiaria() != null) {
      exigirHorasDiariasValidas(ajuste.getHorasDiaria());
      he.setHorasDiarias(ajuste.getHorasDiaria());
    }
    if (ajuste.getPercentagemReferente() != null)
      he.setPercentagemReferente(ajuste.getPercentagemReferente());

    // Recalcula valor se houve ajuste de horas ou percentagem
    if (ajuste.getHorasDiaria() != null || ajuste.getPercentagemReferente() != null) {
      BigDecimal novoValor = calcularValorHoraExtra(
          he.getTiprelId().getId(), he.getDataInicio(), he.getDataFim(),
          he.getPercentagemReferente(), he.getHorasDiarias());
      he.setValorDiario(novoValor);
    }

    if (DocumentoMapper.anexoPreenchidoOuErro(ajuste.getDocumento())) {
        var docsHe = documentoEntityRepository
            .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_HORA_EXTRA.name(), he.getUuid());

        var fun = he.getTiprelId() != null ? he.getTiprelId().getFunId() : null;

        if (docsHe != null && !docsHe.isEmpty()) {
          var existing = docsHe.getFirst();
          var mapped = documentoMapper.toEntity(
              ajuste.getDocumento(),
              estado,
              TableName.RH_T_HORA_EXTRA.name(),
              he.getId(),
              he.getUuid(),
              1L,
              fun);
          existing.setTpDocumentoId(mapped.getTpDocumentoId());
          existing.setUrl(mapped.getUrl());
          existing.setEstado(estado);
          documentoEntityRepository.save(existing);
        } else {
          var novo = documentoMapper.toEntity(
              ajuste.getDocumento(),
              estado,
              TableName.RH_T_HORA_EXTRA.name(),
              he.getId(),
              he.getUuid(),
              1L,
              fun);
          novo.setUuid(UuidCreator.getTimeOrderedEpoch());
          documentoEntityRepository.save(novo);
        }
      }
  }

  /**
   * CORRIGIR (checker): pedido, linhas pendentes e validação P -> C, sem aplicar o payload.
   */
  private Map<String, ?> devolverParaCorrecao(PedidoEntity pedido) {
    var horasExtra = horaExtraRepository.findAllByPedidoId_UuidAndEstado(pedido.getUuid(), Estado.P);
    if (!Estado.P.name().equals(pedido.getEstado()) || horasExtra.isEmpty())
      throw IgrpResponseStatusException.badRequest(
          "Só é possível devolver para correção um pedido de hora extra pendente de validação.");
    var validacao = funcionarioRules.devolverParaCorrecao(pedido.getUuid(), Estado.P, Referencia.HORA_EXTRA);
    validacaoEntityRepository.save(validacao);

    horasExtra.forEach(he -> he.setEstado(Estado.C));
    horaExtraRepository.saveAll(horasExtra);
    pedido.setEstado(Estado.C.name());
    pedidoRepository.save(pedido);

    return respostaCorrecao(pedido, horasExtra.size(), "Pedido de hora extra devolvido para correção.");
  }

  /**
   * Reenvio (maker): aplica os ajustes do formulário e volta a pôr pedido, linhas e validação em P.
   */
  private Map<String, ?> reenviarCorrecao(PedidoEntity pedido, HoraExtraReqDTO req) {
    var horasExtra = horaExtraRepository.findAllByPedidoId_UuidAndEstado(pedido.getUuid(), Estado.C);
    var ajustes = ajustesPorData(req);
    for (var he : horasExtra) {
      var ajuste = ajustes.get(he.getDataInicio());
      if (ajuste != null)
        aplicarAjuste(he, ajuste, Estado.P);
      he.setEstado(Estado.P);
    }
    horaExtraRepository.saveAll(horasExtra);
    // Reenvio com horas ajustadas → a síntese acompanha.
    horasExtra.forEach(this::recalcularHorasExtrasNaSintese);

    pedido.setEstado(Estado.P.name());
    pedidoRepository.save(pedido);
    validacaoEntityRepository.save(funcionarioRules.reabrirParaValidacao(pedido.getUuid(), Referencia.HORA_EXTRA));

    return respostaCorrecao(pedido, horasExtra.size(),
        "Pedido de hora extra corrigido e reenviado para validação.");
  }

  private Map<String, ?> respostaCorrecao(PedidoEntity pedido, int totalRegistos, String mensagem) {
    Map<String, Object> resp = new HashMap<>();
    resp.put("pedidoId", pedido.getId());
    resp.put("pedidoUuid", pedido.getUuid());
    resp.put("estado", pedido.getEstado());
    resp.put("totalRegistos", totalRegistos);
    resp.put("mensagem", mensagem);
    return resp;
  }

  /** Horas extra que não contam na síntese: rejeitadas e eliminadas. P, C e A contam. */
  private static final List<Estado> HORA_EXTRA_NAO_CONTA = List.of(Estado.I, Estado.E);

  /**
   * Síntese do dia (RH_T_HORA_EXTRA.SINTESE_DIARIO_ID só guarda uma, a do 1.º dia do período).
   *
   * <p>Um dia tem uma síntese, venha do relógio, de uma falta ou daqui: se já existe, reaproveita-se;
   * senão cria-se uma MANUAL, como a falta. Antes criava-se sempre uma nova, o que duplicava a síntese
   * de dias já existentes (e a vista do resumo somava as duas).
   */
  private AssiduidadeSinteseDiarioEntity obterOuCriarSintese(FuncionarioEntity fun, LocalDate dia) {
    var existentes = sinteseRepository.findAllByFuncionarioIdAndData(fun, dia);
    if (existentes != null && !existentes.isEmpty())
      return existentes.getFirst();
    var sintese = new AssiduidadeSinteseDiarioEntity();
    sintese.setFuncionarioId(fun);
    sintese.setData(dia);
    sintese.setMes(dia.getMonthValue());
    sintese.setAno(dia.getYear());
    sintese.setFlagRececao("1");
    sintese.setForma(FORMA_MANUAL);
    sintese.setEstado(Estado.A.name());
    return sinteseRepository.save(sintese);
  }

  /**
   * Recalcula RH_ASSIDUIDADE_SINTESE_DIARIA.HORAS_EXTRAS em cada dia do período: soma das horas diárias
   * das horas extra do funcionário que cobrem o dia e não estão rejeitadas/eliminadas. É o mesmo cálculo
   * no registo, no ajuste (validação e reenvio) e na rejeição — assim a síntese acompanha a hora extra e
   * duas horas extra no mesmo dia somam em vez de uma apagar a outra. Só se mexe em HORAS_EXTRAS.
   */
  private void recalcularHorasExtrasNaSintese(FuncionarioEntity fun, LocalDate inicio, LocalDate fim) {
    for (var dia = inicio; !dia.isAfter(fim); dia = dia.plusDays(1)) {
      long soma = horaExtraRepository.somaHorasDiariasNoDia(fun.getId(), dia, HORA_EXTRA_NAO_CONTA);
      var existentes = sinteseRepository.findAllByFuncionarioIdAndData(fun, dia);
      if (soma == 0 && (existentes == null || existentes.isEmpty()))
        continue;
      var sintese = obterOuCriarSintese(fun, dia);
      if (soma > 23) {
        LOGGER.warn("Horas extra sobrepostas somam {}h em {} (fun={}); a síntese só admite até 23h.",
            soma, dia, fun.getId());
        soma = 23;
      }
      sintese.setHorasExtras(soma > 0 ? formatHorasToInterval(soma) : null);
      sinteseRepository.save(sintese);
    }
  }

  private void recalcularHorasExtrasNaSintese(HoraExtraEntity he) {
    recalcularHorasExtrasNaSintese(he.getTiprelId().getFunId(), he.getDataInicio(), he.getDataFim());
  }

  /** Horas inteiras (1-23, ver exigirHorasDiariasValidas) no formato Oracle INTERVAL "+0 HH:00:00". */
  private static String formatHorasToInterval(Long horas) {
    long h = horas == null || horas < 0 ? 0 : horas;
    return String.format("+0 %02d:00:00", h);
  }


  // ----------------------------------------------------------------
  // Eliminar (folha de transações: "Eliminar Hora Extra. Deve passar por validação. Deve deixar
  // eliminar somente se não tem um processamento")
  // ----------------------------------------------------------------

  /**
   * Age no pedido inteiro, como a lista. Pendente (P/C): sai logo. Validado (A): fica um pedido de
   * eliminação para o validador decidir. Em qualquer caso, nenhuma linha pode ter sido apanhada pelo
   * processamento salarial (DEF_REM_ID, que só o procedimento preenche — o critério da falta).
   */
  @Transactional
  public Map<String, ?> eliminarHoraExtra(EliminarHoraExtraCommand command) {
    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador do pedido é obrigatório");
    var pedido = pedidoRepository.findByUuid(UUID.fromString(command.getPedidoId()))
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Pedido não encontrado"));

    var linhas = linhasVivas(pedido);
    garantirEliminavel(pedido, linhas);
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(pedido.getUuid(), Referencia.HORA_EXTRA);

    if (Estado.P.name().equals(pedido.getEstado()) || Estado.C.name().equals(pedido.getEstado())) {
      eliminarAgora(pedido, linhas);
      return EliminacaoResposta.de(true, pedido.getUuid(), null);
    }

    var tiprel = linhas.getFirst().getTiprelId();
    var funcionario = pedido.getFunId() != null ? pedido.getFunId() : (tiprel != null ? tiprel.getFunId() : null);
    var validacao = eliminacaoValidacaoService.pedir(
        funcionario, tiprel, Referencia.HORA_EXTRA, pedido.getId(), pedido.getUuid(),
        AssiduidadeCampos.T_PEDIDO, assiduidadeCampos.pedido(), pedido);
    return EliminacaoResposta.de(false, pedido.getUuid(), validacao);
  }

  @Override
  public Referencia referencia() {
    return Referencia.HORA_EXTRA;
  }

  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    var pedido = pedidoRepository.findByUuid(referenciaUuid)
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Pedido não encontrado"));
    if (!Estado.A.name().equals(pedido.getEstado()))
      throw IgrpResponseStatusException.badRequest("Este pedido de hora extra já não está ativo e não pode ser eliminado.");
    var linhas = linhasVivas(pedido);
    garantirEliminavel(pedido, linhas);
    eliminarAgora(pedido, linhas);
  }

  private List<HoraExtraEntity> linhasVivas(PedidoEntity pedido) {
    var linhas = horaExtraRepository.findAllByPedidoId_Uuid(pedido.getUuid()).stream()
        .filter(he -> he.getEstado() != Estado.E)
        .toList();
    if (linhas.isEmpty() || Estado.E.name().equals(pedido.getEstado()))
      throw IgrpResponseStatusException.badRequest("Este pedido de hora extra já foi eliminado.");
    return linhas;
  }

  private void garantirEliminavel(PedidoEntity pedido, List<HoraExtraEntity> linhas) {
    if (Estado.I.name().equals(pedido.getEstado()))
      throw IgrpResponseStatusException.badRequest(
          "Este pedido de hora extra foi rejeitado no despacho e não pode ser eliminado.");
    long processadas = linhas.stream().filter(he -> he.getDefRemId() != null).count();
    if (processadas > 0)
      throw IgrpResponseStatusException.badRequest(
          "Não é possível eliminar este pedido: " + processadas
              + " hora(s) extra já foram apanhadas pelo processamento salarial.");
  }

  /** Linhas, anexos, validação do registo e pedido saem juntos; a síntese do dia deixa de as contar. */
  private void eliminarAgora(PedidoEntity pedido, List<HoraExtraEntity> linhas) {
    for (var he : linhas) {
      he.setEstado(Estado.E);
      horaExtraRepository.save(he);
      var anexos = documentoEntityRepository
          .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_HORA_EXTRA.name(), he.getUuid());
      if (anexos != null && !anexos.isEmpty()) {
        anexos.forEach(a -> a.setEstado(Estado.E));
        documentoEntityRepository.saveAll(anexos);
      }
    }
    horaExtraRepository.flush();
    linhas.forEach(this::recalcularHorasExtrasNaSintese);

    for (var estado : List.of(Estado.P, Estado.C))
      funcionarioRules.getValidacaoByReferenciaUuid(pedido.getUuid(), estado, TipoAcao.INSERT, Referencia.HORA_EXTRA)
          .ifPresent(v -> {
            v.setEstado(Estado.E);
            validacaoEntityRepository.save(v);
          });

    pedido.setEstado(Estado.E.name());
    pedido.setEtapa("FINALIZADO");
    pedidoRepository.save(pedido);
  }

}
