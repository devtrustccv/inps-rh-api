package cv.inps.rh.missaoservico.application.services;

import cv.inps.rh.emprestimo.application.constants.ProcessStepAction;
import cv.inps.rh.missaoservico.application.constants.EtapaProcesso;
import cv.inps.rh.missaoservico.application.constants.Parecer;
import cv.inps.rh.missaoservico.application.constants.ResponsavelParecer;
import cv.inps.rh.missaoservico.application.constants.TipoProcesso;
import cv.inps.rh.missaoservico.application.dto.MissaoColaboradorResponseDTO;
import cv.inps.rh.missaoservico.application.dto.OpcaoDominioResponseDTO;
import cv.inps.rh.missaoservico.application.dto.MissaoNotificacaoRequestDTO;
import cv.inps.rh.missaoservico.application.dto.MissaoProcessoResponseDTO;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.DomainEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DomainEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoPrestadorEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoColaboradorEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoPrestadorEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoProcessoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoServicoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TipoDocumentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoColaboradorEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoRequisicaoColabEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoRequisicaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoProcessoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ParamNotificacaoEntityRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Apoio comum aos ecrãs dos processos de missão: resolução do processo e conteúdo das notificações. */
@Component
@RequiredArgsConstructor
public class MissaoProcessoSupport {

  public static final String ESTADO_ATIVO = "A";
  public static final String ESTADO_INATIVO = "I";

  /** REFERENCIA_NAME do PDF gerado da requisição — distinto da proposta anexada (RH_T_MISSAO_REQUISICAO). */
  public static final String REF_DOC_REQUISICAO_PDF = "RH_T_MISSAO_REQUISICAO_PDF";
  /**
   * Anexo do ecrã de Cabimentação (nota de transferência do cabimento manual, spec). Referência própria:
   * com RH_T_MISSAO_LOGISTICA partilhava a das faturas da linha (spec 4.2) e o cabimento sobrescrevia uma.
   */
  public static final String REF_DOC_CABIMENTO = "RH_T_MISSAO_LOGISTICA_CABIMENTO";

  private static final String ACTION_NEXT = "NEXT";

  private final MissaoProcessoEntityRepository missaoProcessoRepository;
  private final MissaoColaboradorEntityRepository missaoColaboradorRepository;
  private final ParamNotificacaoEntityRepository paramNotificacaoRepository;
  private final MissaoRequisicaoEntityRepository missaoRequisicaoRepository;
  private final MissaoRequisicaoColabEntityRepository missaoRequisicaoColabRepository;
  private final MissaoPrestadorEntityRepository missaoPrestadorRepository;
  private final DomainEntityRepository domainEntityRepository;
  private final EntityManager entityManager;
  private final cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaEntityRepository missaoLogisticaRepository;
  private final cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaDetEntityRepository missaoLogisticaDetRepository;

  public record Conteudo(String assunto, String corpo) {}

  public static final String ESTADO_FINALIZADO = "FINALIZADO";

  /**
   * Processo {@code tipoProcesso} da missão. Nas escritas recusa missões canceladas e finalizadas —
   * o processo pode ainda estar activo, mas a missão já não admite alterações (MS-019: uma missão
   * paga aceitava prestadores, requisições, logística, pareceres e cabimento).
   */
  public MissaoProcessoEntity processo(UUID missaoUuid, String tipoProcesso, boolean escrita) {
    return processo(missaoUuid, tipoProcesso, escrita, false);
  }

  /**
   * Como {@link #processo(UUID, String, boolean)}; {@code permiteFinalizada} deixa escrever numa
   * missão finalizada — só a avaliação dos prestadores, que se faz depois de o serviço ser prestado.
   */
  public MissaoProcessoEntity processo(UUID missaoUuid, String tipoProcesso, boolean escrita,
                                       boolean permiteFinalizada) {
    var tipo = TipoProcesso.fromCodeOrThrow(tipoProcesso != null ? tipoProcesso.trim().toUpperCase() : null);
    var processo = missaoProcessoRepository.findByMissaoAndTipoOrThrow(missaoUuid, tipo.name());
    if (escrita)
      garantirAlteravel(processo.getMissaoServId(), permiteFinalizada);
    return processo;
  }

  private void garantirAlteravel(MissaoServicoEntity missao, boolean permiteFinalizada) {
    if (ESTADO_INATIVO.equals(missao.getEstado()))
      throw IgrpResponseStatusException.badRequest("A missão está cancelada e não admite alterações");
    if (!permiteFinalizada && ESTADO_FINALIZADO.equals(missao.getEstado()))
      throw IgrpResponseStatusException.badRequest(
          "A missão " + nrMissaoFormatado(missao) + " está finalizada e não admite alterações");
  }

  /**
   * Alimentação incluída no alojamento de cada colaborador (linhas activas do processo ALOJAMENTO),
   * por id de RH_T_MISSAO_COLABORADOR. É o que decide a fracção da ajuda de custo — partilhado pela
   * escrita (cálculo) e pela leitura (mostrar a fracção aplicada, MS-013).
   */
  public java.util.Map<Long, String> alimentacaoPorColaborador(UUID missaoUuid) {
    var linhas = missaoLogisticaRepository.findAllByMissaoServId_Uuid(missaoUuid).stream()
        .filter(l -> ESTADO_ATIVO.equals(l.getEstado()) && TipoProcesso.ALOJAMENTO.name().equals(l.getReferencia()))
        .toList();
    var out = new java.util.HashMap<Long, String>();
    if (linhas.isEmpty())
      return out;
    var porId = new java.util.HashMap<Long, cv.inps.rh.shared.infrastructure.persistence.entity.MissaoLogisticaEntity>();
    linhas.forEach(l -> porId.put(l.getId(), l));
    for (var det : missaoLogisticaDetRepository.findAllByMissaoLogistId_IdIn(new java.util.ArrayList<>(porId.keySet()))) {
      if (ESTADO_ATIVO.equals(det.getEstado())) {
        out.putIfAbsent(det.getMissaoColabId().getId(), porId.get(det.getMissaoLogistId().getId()).getFlgAlimentacao());
      }
    }
    return out;
  }

  /**
   * Fracção do valor diário base da ajuda de custo (spec): 1 (100%) sem alojamento pago pela
   * instituição, 2/3 com alojamento sem alimentação, 1/3 com alojamento e alimentação.
   */
  public static String fracaoAjudaCusto(boolean incluiAlojamento, String flgAlimentacao) {
    if (!incluiAlojamento)
      return "1";
    return "SIM".equalsIgnoreCase(flgAlimentacao) ? "1/3" : "2/3";
  }

  public boolean isNext(ProcessStepAction action) {
    return action != null && ACTION_NEXT.equals(action.getCode());
  }

  /**
   * MS-025: o ecrã da etapa só é editável com a missão e o processo activos e o processo exactamente
   * nessa etapa — as mesmas condições em que o parecer, o cabimento e a autorização se deixam emitir.
   * Uma etapa já concluída abre em só consulta.
   */
  public boolean editavelNaEtapa(MissaoProcessoEntity processo, EtapaProcesso etapa) {
    var missao = processo.getMissaoServId();
    return ESTADO_ATIVO.equals(missao.getEstado())
        && ESTADO_ATIVO.equals(processo.getEstado())
        && etapa.name().equals(processo.getEtapa());
  }

  public String nrMissaoFormatado(MissaoServicoEntity missao) {
    if (missao == null || missao.getNrMissao() == null)
      return null;
    return missao.getAno() != null ? missao.getNrMissao() + "/" + missao.getAno() : String.valueOf(missao.getNrMissao());
  }

  public MissaoProcessoResponseDTO toProcessoDto(MissaoProcessoEntity p) {
    var dto = new MissaoProcessoResponseDTO();
    dto.setId(p.getId());
    dto.setUuid(p.getUuid());
    dto.setTipoProcesso(p.getTipoProcesso());
    dto.setTipoProcessoDesc(TipoProcesso.fromCodeOrThrow(p.getTipoProcesso()).getDescricao());
    dto.setEtapa(p.getEtapa());
    var etapa = EtapaProcesso.fromCode(p.getEtapa());
    dto.setEtapaDesc(etapa != null ? etapa.getDescricao() : p.getEtapa());
    dto.setEstado(p.getEstado());
    return dto;
  }

  public MissaoColaboradorResponseDTO toColaboradorDto(MissaoColaboradorEntity c) {
    var dto = new MissaoColaboradorResponseDTO();
    dto.setId(c.getId());
    dto.setUuid(c.getUuid());
    dto.setEstado(c.getEstado());
    var fun = c.getFunId();
    dto.setNumDocumento(StringUtils.hasText(c.getNumDocumento()) ? c.getNumDocumento() : fun != null ? fun.getNumDocumento() : null);
    dto.setInstitId(c.getInstitId());
    dto.setFunId(fun != null ? fun.getId() : null);
    dto.setFunUuid(fun != null ? fun.getUuid() : null);
    dto.setNomeColaborador(fun != null ? fun.getNome() : null);
    return dto;
  }

  /** Tipo de documento pela REFERENCIA de RH_T_TIPOS_DOCUMENTOS — ex.: EMISSAO_REQUISICAO. */
  public Optional<TipoDocumentoEntity> tipoDocumento(String referencia) {
    return entityManager
        .createQuery("select t from TipoDocumentoEntity t where t.referencia = :referencia order by t.id", TipoDocumentoEntity.class)
        .setParameter("referencia", referencia)
        .setMaxResults(1)
        .getResultStream()
        .findFirst();
  }

  /** Variáveis disponíveis nos templates das notificações da missão: {nrMissao}, {destino}, … */
  public Map<String, String> varsMissao(MissaoServicoEntity missao, TipoProcesso tipo) {
    var vars = varsMissao(missao);
    vars.put("tipoProcesso", tipo.getDescricao());
    return vars;
  }

  /** Variáveis da missão sem processo — para as notificações que dizem respeito à missão inteira. */
  public Map<String, String> varsMissao(MissaoServicoEntity missao) {
    var nrColaboradores = missaoColaboradorRepository.findAllByMissaoServId_Uuid(missao.getUuid()).stream()
        .filter(c -> ESTADO_ATIVO.equals(c.getEstado()))
        .count();
    var vars = new LinkedHashMap<String, String>();
    vars.put("nrMissao", nrMissaoFormatado(missao));
    vars.put("destino", missao.getDescricaoDestino() != null ? missao.getDescricaoDestino() : "");
    vars.put("dataInicio", missao.getDataInicio() != null ? missao.getDataInicio().toString() : "");
    vars.put("dataFim", missao.getDataFim() != null ? missao.getDataFim().toString() : "");
    vars.put("nrDias", missao.getNrDias() != null ? String.valueOf(missao.getNrDias()) : "");
    vars.put("nrColaboradores", String.valueOf(nrColaboradores));
    return vars;
  }

  /**
   * Conteúdo do pedido de proposta aos prestadores (template MISSAO_PRESTADOR). O que o utilizador
   * editou prevalece; sem edição usa-se o template activo; sem template, um texto por defeito.
   */
  public Conteudo conteudoPedidoProposta(Map<String, String> vars, MissaoNotificacaoRequestDTO editado) {
    return conteudo("MISSAO_PRESTADOR", vars, editado,
        "Pedido de Proposta - " + vars.get("tipoProcesso") + " - Missão Nº " + vars.get("nrMissao"),
        corpoPedidoPropostaPorDefeito(vars));
  }

  /**
   * Conteúdo do email da requisição ao prestador (template MISSAO_EMISSAO_REQUISICAO). Além das
   * variáveis da missão aceita {nrRequisicao}, {valorTotal} e {colaboradores}.
   */
  public Conteudo conteudoRequisicao(Map<String, String> vars) {
    return conteudo("MISSAO_EMISSAO_REQUISICAO", vars, null,
        "Requisição " + vars.get("nrRequisicao") + " - Missão Nº " + vars.get("nrMissao"),
        "Exmo(a) Sr(a),\n\n"
            + "Requisita-se o serviço de " + vars.get("tipoProcesso") + " para a missão de serviço Nº "
            + vars.get("nrMissao") + ", conforme a proposta apresentada:\n"
            + "- Nota de encomenda: " + vars.get("nrRequisicao") + "\n"
            + "- Destino: " + vars.get("destino") + "\n"
            + "- Datas: " + vars.get("dataInicio") + " a " + vars.get("dataFim") + "\n"
            + "- Colaboradores: " + vars.get("colaboradores") + "\n"
            + "- Valor total: " + vars.get("valorTotal") + "\n\n"
            + "Com os melhores cumprimentos,\nINPS - Recursos Humanos");
  }

  /** Prestador activo do processo pelo uuid de RH_T_MISSAO_PRESTADOR; 404 se não pertencer ao processo. */
  public MissaoPrestadorEntity prestadorDoProcesso(MissaoProcessoEntity processo, String missaoPrestUuid) {
    var uuid = IdentificadorUnico.from(missaoPrestUuid).valor();
    return missaoPrestadorRepository.findByUuid(uuid)
        .filter(p -> p.getMissaoProcessoId() != null
            && processo.getId().equals(p.getMissaoProcessoId().getId())
            && ESTADO_ATIVO.equals(p.getEstado()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Prestador não encontrado neste processo: " + uuid));
  }

  /**
   * Prestador de qualquer processo da missão, pelo uuid de RH_T_MISSAO_PRESTADOR. Usado pelos ecrãs
   * da missão inteira, onde o tipo de processo não vem no caminho: é o próprio prestador que o diz.
   */
  public MissaoPrestadorEntity prestadorDaMissao(UUID missaoUuid, UUID missaoPrestUuid, boolean escrita) {
    var prestador = missaoPrestadorRepository.findByUuid(missaoPrestUuid)
        .filter(x -> x.getMissaoProcessoId() != null
            && x.getMissaoProcessoId().getMissaoServId() != null
            && missaoUuid.equals(x.getMissaoProcessoId().getMissaoServId().getUuid())
            && ESTADO_ATIVO.equals(x.getEstado()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Prestador não encontrado nesta missão: " + missaoPrestUuid));
    // Só as avaliações usam isto, e essas continuam permitidas numa missão finalizada.
    if (escrita)
      garantirAlteravel(prestador.getMissaoProcessoId().getMissaoServId(), true);
    return prestador;
  }

  /**
   * Opções do domínio AVALIACAO_FORNECEDOR para uma referência (AVALIACAO, PESO, DESIGNACAO), como
   * valor → descrição, pela ordem de registo.
   */
  public LinkedHashMap<String, String> dominioAvaliacaoFornecedor(String referencia) {
    var out = new LinkedHashMap<String, String>();
    domainEntityRepository.findByDominioAndReferenciaAndEstado("AVALIACAO_FORNECEDOR", referencia, Estado.A).stream()
        .sorted(Comparator.comparing(DomainEntity::getId))
        .forEach(d -> out.putIfAbsent(d.getValor(), d.getDescricao()));
    return out;
  }

  /** Peso de cada critério: o do domínio (referência PESO: valor = peso, descrição = critério) ou o da spec. */
  public Map<String, Integer> pesosAvaliacao() {
    var pesos = new HashMap<>(AvaliacaoPrestadorCalculo.PESOS_POR_DEFEITO);
    for (var d : domainEntityRepository.findByDominioAndReferenciaAndEstado("AVALIACAO_FORNECEDOR", "PESO", Estado.A)) {
      if (d.getDescricao() == null || d.getValor() == null)
        continue;
      try {
        pesos.put(d.getDescricao().trim(), Integer.parseInt(d.getValor().trim()));
      } catch (NumberFormatException ignored) {
        // peso mal parametrizado: fica o da spec
      }
    }
    return pesos;
  }

  /**
   * Aviso ao colaborador de que a logística do processo está registada. O ecrã da spec tem texto
   * próprio por processo (ex.: "Emissão de Bilhete de Viagem"), por isso procura-se primeiro o
   * template MISSAO_LOGISTICA_COLABORADOR_{TIPO} e só depois o genérico MISSAO_LOGISTICA_COLABORADOR.
   */
  public Conteudo conteudoLogisticaColaborador(TipoProcesso tipo, Map<String, String> vars, MissaoNotificacaoRequestDTO editado) {
    var especifico = "MISSAO_LOGISTICA_COLABORADOR_" + tipo.name();
    var tipoTemplate = paramNotificacaoRepository.findFirstByTipoNotificacaoAndEstadoOrderByIdDesc(especifico, ESTADO_ATIVO).isPresent()
        ? especifico
        : "MISSAO_LOGISTICA_COLABORADOR";
    return conteudo(tipoTemplate, vars, editado,
        "Detalhes da sua Missão Nº " + vars.get("nrMissao") + " - " + vars.get("tipoProcesso"),
        "Exmo(a) Colaborador(a),\n\n"
            + "Informamos que a logística de " + vars.get("tipoProcesso") + " da sua missão de serviço Nº "
            + vars.get("nrMissao") + " está tratada.\n"
            + "- Destino: " + vars.get("destino") + "\n"
            + "- Datas: " + vars.get("dataInicio") + " a " + vars.get("dataFim") + "\n\n"
            + "Com os melhores cumprimentos,\nINPS - Recursos Humanos");
  }

  /** Confirmação ao colaborador de que a missão foi registada e autorizada (template MISSAO_CONFIRMACAO_PEDIDO). */
  public Conteudo conteudoConfirmacaoPedido(Map<String, String> vars) {
    return conteudo("MISSAO_CONFIRMACAO_PEDIDO", vars, null,
        "Confirmação da Missão Nº " + vars.get("nrMissao"),
        "Exmo(a) Colaborador(a),\n\n"
            + "Confirmamos que o pedido da missão de serviço Nº " + vars.get("nrMissao")
            + " foi registado e autorizado.\n"
            + "- Destino: " + vars.get("destino") + "\n"
            + "- Datas: " + vars.get("dataInicio") + " a " + vars.get("dataFim")
            + " (" + vars.get("nrDias") + " dia(s))\n\n"
            + "Receberá os detalhes da logística assim que estiverem confirmados.\n\n"
            + "Com os melhores cumprimentos,\nINPS - Recursos Humanos");
  }

  /**
   * Informação ao colaborador sobre a ajuda de custo paga (template MISSAO_AJUDA_CUSTO). Além das
   * variáveis da missão aceita {valorDiario}, {nrDiasAjuda}, {valorTotal}, {referenciaPagamento} e
   * {dataPagamento}.
   */
  public Conteudo conteudoAjudaCusto(Map<String, String> vars) {
    return conteudo("MISSAO_AJUDA_CUSTO", vars, null,
        "Ajuda de Custo - Missão Nº " + vars.get("nrMissao"),
        "Exmo(a) Colaborador(a),\n\n"
            + "Informamos que foi efetuado o pagamento da ajuda de custo da missão de serviço Nº "
            + vars.get("nrMissao") + ".\n"
            + "- Valor diário: " + vars.get("valorDiario") + "\n"
            + "- Nº de dias: " + vars.get("nrDiasAjuda") + "\n"
            + "- Valor total: " + vars.get("valorTotal") + "\n"
            + "- Referência do pagamento: " + vars.get("referenciaPagamento") + "\n"
            + "- Data do pagamento: " + vars.get("dataPagamento") + "\n\n"
            + "Com os melhores cumprimentos,\nINPS - Recursos Humanos");
  }

  /**
   * Aviso de alteração da missão aos envolvidos (template MISSAO_ALTERACAO). Além das variáveis da
   * missão aceita {alteracoes}: uma linha por campo alterado, com o valor anterior.
   */
  public Conteudo conteudoAlteracao(Map<String, String> vars) {
    return conteudo("MISSAO_ALTERACAO", vars, null,
        "Alteração da Missão Nº " + vars.get("nrMissao"),
        "Exmo(a) Sr(a),\n\n"
            + "Informamos que a missão de serviço Nº " + vars.get("nrMissao") + " foi alterada:\n"
            + vars.get("alteracoes") + "\n\n"
            + "Com os melhores cumprimentos,\nINPS - Recursos Humanos");
  }

  /**
   * Prestador a que cada colaborador ficou associado nas requisições activas do processo
   * (id de RH_T_MISSAO_COLABORADOR → prestador). Colaboradores sem requisição não aparecem.
   */
  public Map<Long, MissaoPrestadorEntity> prestadorPorColaborador(MissaoProcessoEntity processo) {
    var out = new HashMap<Long, MissaoPrestadorEntity>();
    var ids = missaoRequisicaoRepository.findAllByMissaoPrestId_MissaoProcessoId_IdOrderByIdAsc(processo.getId()).stream()
        .filter(r -> ESTADO_ATIVO.equals(r.getEstado()))
        .map(r -> r.getId())
        .toList();
    if (ids.isEmpty())
      return out;
    for (var rc : missaoRequisicaoColabRepository.findAllByMissaoRequisicaoId_IdIn(ids)) {
      if (ESTADO_ATIVO.equals(rc.getEstado())) {
        out.putIfAbsent(rc.getMissaoColabId().getId(), rc.getMissaoRequisicaoId().getMissaoPrestId());
      }
    }
    return out;
  }

  private Conteudo conteudo(String tipoNotificacao, Map<String, String> vars, MissaoNotificacaoRequestDTO editado,
                            String assuntoPorDefeito, String corpoPorDefeito) {
    var template = paramNotificacaoRepository.findFirstByTipoNotificacaoAndEstadoOrderByIdDesc(tipoNotificacao, ESTADO_ATIVO);

    var assunto = editado != null && StringUtils.hasText(editado.getAssunto())
        ? editado.getAssunto()
        : template.map(t -> substituir(t.getAssunto(), vars)).filter(StringUtils::hasText).orElse(assuntoPorDefeito);

    var corpo = editado != null && StringUtils.hasText(editado.getCorpoEmail())
        ? editado.getCorpoEmail()
        : template.map(t -> substituir(t.getCorpo(), vars)).filter(StringUtils::hasText).orElse(corpoPorDefeito);

    return new Conteudo(assunto, corpo);
  }

  private String corpoPedidoPropostaPorDefeito(Map<String, String> vars) {
    return "Exmo(a) Sr(a),\n\n"
        + "Solicita-se o envio de proposta (fatura proforma) de " + vars.get("tipoProcesso")
        + " para a missão de serviço com os seguintes dados:\n"
        + "- Nº Missão: " + vars.get("nrMissao") + "\n"
        + "- Destino: " + vars.get("destino") + "\n"
        + "- Data de partida: " + vars.get("dataInicio") + "\n"
        + "- Data de regresso: " + vars.get("dataFim") + "\n"
        + "- Nº de colaboradores: " + vars.get("nrColaboradores") + "\n\n"
        + "Aguardamos a vossa proposta.\n\nCom os melhores cumprimentos,\nINPS - Recursos Humanos";
  }

  /**
   * Corpo pronto para o email. O procedimento de envio usa text/html, e os textos (templates e
   * edição no ecrã) são texto simples: sem conversão, as quebras de linha perdem-se. Um corpo que já
   * traga HTML segue como está.
   */
  public static String corpoHtml(String corpo) {
    if (corpo == null || corpo.matches("(?s).*<(p|br|div|table|html)\\b.*"))
      return corpo;
    return org.springframework.web.util.HtmlUtils.htmlEscape(corpo).replace("\r\n", "\n").replace("\n", "<br/>");
  }

  private String substituir(String template, Map<String, String> vars) {
    if (template == null)
      return null;
    for (var entry : vars.entrySet()) {
      template = template.replace("{" + entry.getKey() + "}", entry.getValue() != null ? entry.getValue() : "");
    }
    return template;
  }

  /**
   * Opções dos <i>selects</i> dos ecrãs. Vão na resposta do próprio ecrã — como já acontecia com as
   * da avaliação do prestador — para o front-end não ter de replicar os domínios em código.
   */
  public List<OpcaoDominioResponseDTO> opcoesParecer() {
    return Arrays.stream(Parecer.values())
        .map(p -> new OpcaoDominioResponseDTO(p.name(), p.getDescricao()))
        .toList();
  }

  /** Só os responsáveis da Aprovação RH: o parecer da UGAL é emitido no ecrã anterior. */
  public List<OpcaoDominioResponseDTO> opcoesResponsavelAprovacaoRh() {
    return Stream.of(ResponsavelParecer.COORDENADOR_RH, ResponsavelParecer.DIRECTOR_RH)
        .map(r -> new OpcaoDominioResponseDTO(r.name(), r.getDescricao()))
        .toList();
  }

  public List<OpcaoDominioResponseDTO> opcoesEtapa() {
    return Arrays.stream(EtapaProcesso.values())
        .map(e -> new OpcaoDominioResponseDTO(e.name(), e.getDescricao()))
        .toList();
  }

  public List<OpcaoDominioResponseDTO> opcoesTipoProcesso() {
    return Arrays.stream(TipoProcesso.values())
        .map(t -> new OpcaoDominioResponseDTO(t.name(), t.getDescricao()))
        .toList();
  }
}
