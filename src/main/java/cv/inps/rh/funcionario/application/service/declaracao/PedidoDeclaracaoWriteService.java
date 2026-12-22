package cv.inps.rh.funcionario.application.service.declaracao;

import cv.inps.rh.shared.application.constants.EstadoNotificacao;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.commands.EditarPedidoDeclaracaoCommand;
import cv.inps.rh.funcionario.application.commands.EliminarPedidoDeclaracaoCommand;
import cv.inps.rh.funcionario.application.commands.NovoPedidoDeclaracaoCommand;
import cv.inps.rh.funcionario.application.service.detalhe.DossierCampos;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoResposta;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.application.detalhe.DetalheAlteracoes;
import cv.inps.rh.funcionario.application.commands.SubmeterAnalisePedidoDeclaracaoCommand;
import cv.inps.rh.funcionario.application.commands.ValidacaoPedidoDeclaracaoCommand;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.infrastructure.mappers.DocumentoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TableName;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.application.services.EmailService;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.ValidationUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RequiredArgsConstructor
@Service
public class PedidoDeclaracaoWriteService implements EliminacaoRegisto {

    private static final Logger LOGGER = LoggerFactory.getLogger(PedidoDeclaracaoWriteService.class);

    private final FuncionarioEntityRepository funcionarioRepository;
    private final PedidoEntityRepository pedidoRepository;
    private final DeclaracaoEntityRepository declaracaoRepository;
    private final DocumentoMapper documentoMapper;
    private final DocumentoEntityRepository documentoEntityRepository;
    private final NotificacaoEntityRepository notificacaoRepository;
    private final ParamNotificacaoEntityRepository paramNotificacaoRepository;
    private final EmailService emailService;

    private final FuncionarioRules funcionarioRules;
    private final OrdemServicoWriteService ordemServicoWriteService;
    private final DomainEntityRepository domainEntityRepository;
    private final ValidacaoEntityRepository validacaoEntityRepository;
    private final EliminacaoValidacaoService eliminacaoValidacaoService;
    private final DossierCampos dossierCampos;
    private final DetalheAlteracoes detalheAlteracoes;

    /** QA TR-09: o tipo tem de ser um valor de ORDEM_SERVICO_DECLARACAO com referência DECLARACAO. */
    private String tipoDeclaracaoValido(String valor) {
        var tipo = ValidationUtil.trimToNull(valor);
        if (tipo == null)
            throw IgrpResponseStatusException.badRequest("Indique o Tipo de Declaração.");
        if (!domainEntityRepository.getActiveDomainAndReferenciaByCode(
                PedidoDeclaracaoReadService.DOMINIO_TIPO, PedidoDeclaracaoReadService.REFERENCIA_TIPO).containsKey(tipo))
            throw IgrpResponseStatusException.badRequest("Tipo de Declaração inválido: " + tipo + ".");
        return tipo;
    }

    /** QA TR-17: todos os endpoints do pedido identificam-no pelo uuid (o GET e o PDF já o faziam). */
    private DeclaracaoEntity declaracaoPorUuid(String id) {
        final UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw IgrpResponseStatusException.badRequest("Identificador do pedido inválido: " + id + " (esperado o uuid).");
        }
        return declaracaoRepository.findByUuid(uuid)
            .orElseThrow(() -> IgrpResponseStatusException.notFound("Pedido de declaração não encontrado: " + id));
    }

    @Transactional
    public SuccessResponseDTO saveNovoPedido(NovoPedidoDeclaracaoCommand command) {

        var tipoDeclaracao = tipoDeclaracaoValido(command.getPedidodeclaracao().getTipoDeclaracao());

        FuncionarioEntity funcionario = funcionarioRepository
                .findByUuidOrThrow(command.getPedidodeclaracao().getFunId());

        var tiposRelacionamento = funcionarioRules
            .getTipoRelacionamentoAtual(funcionario.getUuid());

        PedidoEntity pedido = new PedidoEntity();
        pedido.setFunId(funcionario);
        pedido.setOrigem("RH");
        pedido.setTipoPedido("DECLARACAO");
        pedido.setEtapa("PEDIDO");
        pedido.setEstado(Estado.A.name());
        pedido.setUuid(UUID.randomUUID());

        PedidoEntity savedPedido = pedidoRepository.save(pedido);


        DeclaracaoEntity declaracao = new DeclaracaoEntity();
        declaracao.setPedidoId(savedPedido);
        declaracao.setFunId(funcionario);
        declaracao.setTiprelId(tiposRelacionamento);

        declaracao.setTipoDeclaracao(tipoDeclaracao);
        declaracao.setFinalidade(ValidationUtil.trimToNull(command.getPedidodeclaracao().getFinalidade()));
        declaracao.setEntidadeDestinado(ValidationUtil.trimToNull(command.getPedidodeclaracao().getEntidadeDestinado()));
        declaracao.setDataPedido(command.getPedidodeclaracao().getDataPedido());
        declaracao.setObs(ValidationUtil.trimToNull(command.getPedidodeclaracao().getObs()));
        declaracao.setEstado(Estado.P.name());
        declaracao.setUuid(UUID.randomUUID());


        // A análise faz-se no próprio registo (já não há "Em conformidade" nem botão Analisar):
        // fica a observação da análise e o pedido segue para validação.
        var decisaoAnalise = ValidationUtil.trimToNull(command.getPedidodeclaracao().getDecisaoAnalise());
        var obsAnalise = ValidationUtil.trimToNull(command.getPedidodeclaracao().getObsAnalise());
        if (decisaoAnalise != null || obsAnalise != null) {
            declaracao.setDecisaoAnalise(decisaoAnalise);
            declaracao.setObsAnalise(obsAnalise);
        }
        savedPedido.setEtapa("VALIDACAO");

        DeclaracaoEntity savedDeclaracao = declaracaoRepository.save(declaracao);

        // O pedido entra na lista de Validação (RH_T_VALIDACAO), como os outros pedidos.
        var validacao = new ValidacaoEntity();
        validacao.setTipoAccao(TipoAcao.INSERT.name());
        validacao.setReferenciaName(Referencia.DECLARACAO.name());
        validacao.setReferenciaId(savedDeclaracao.getId());
        validacao.setReferenciaUuid(savedDeclaracao.getUuid());
        validacao.setEstado(Estado.P);
        validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
        validacao.setFunId(funcionario);
        validacao.setTiprelId(tiposRelacionamento);
        validacaoEntityRepository.save(validacao);

      if (command.getPedidodeclaracao().getAnexos() != null && !command.getPedidodeclaracao().getAnexos().isEmpty()) {
        List<DocumentoEntity> documentos = new java.util.ArrayList<>();
        for (var d : command.getPedidodeclaracao().getAnexos()) {
          if (!DocumentoMapper.anexoPreenchidoOuErro(d)) continue; // linha de anexo vazia do formulário
          var doc = documentoMapper.toEntity(
              d,
              Estado.P,
              TableName.RH_T_DECLARACAO.name(),
              savedDeclaracao.getId(),
              savedDeclaracao.getUuid(),
              1L,
              funcionario);
          doc.setUuid(UuidCreator.getTimeOrderedEpoch());
          documentos.add(doc);
        }
        documentoEntityRepository.saveAll(documentos);
      }


        return new SuccessResponseDTO(true, savedDeclaracao.getUuid().toString(), "Pedido de declaração registado.", List.of());
    }

    @Transactional
    public SuccessResponseDTO submeterAnalise(SubmeterAnalisePedidoDeclaracaoCommand command) {
        DeclaracaoEntity declaracao = declaracaoPorUuid(command.getId());
        funcionarioRules.garantirEditavel(declaracao.getEstado());

        declaracao.setDecisaoAnalise(ValidationUtil.trimToNull(command.getPedidodeclaracaoanalise().getDecisaoAnalise()));
        declaracao.setObsAnalise(ValidationUtil.trimToNull(command.getPedidodeclaracaoanalise().getObsAnalise()));

        PedidoEntity pedido = declaracao.getPedidoId();
        if (pedido != null) {
            pedido.setEtapa("ANALISE");
            pedidoRepository.save(pedido);
        }

        declaracaoRepository.save(declaracao);

        return new SuccessResponseDTO(true, declaracao.getUuid().toString(), "Análise submetida com sucesso.", List.of());
    }

    @Transactional
    public SuccessResponseDTO validarPedido(ValidacaoPedidoDeclaracaoCommand command) {

        // Terceiro caminho da validação (SIM / NAO / CORRIGIR). O fluxo de correção ainda não está
        // implementado: por agora CORRIGIR é um NO-OP — regista no log e devolve 200 com mensagem, SEM
        // validar, actualizar ou mudar qualquer estado. Guard no topo para não tocar em nada.
        if (ValidationUtil.isCorrigir(command.getPedidodeclaracaovalidacao().getValidar())) {
            LOGGER.info("[CORRIGIR] DECLARACAO (id={}): opção 'Corrigir' ainda não implementada; nenhuma alteração aplicada.",
                command.getId());
            return new SuccessResponseDTO(false, null, ValidationUtil.MSG_CORRIGIR_NAO_IMPLEMENTADO, List.of());
        }

        DeclaracaoEntity declaracao = declaracaoPorUuid(command.getId());
        funcionarioRules.garantirEditavel(declaracao.getEstado());
        PedidoEntity pedido = declaracao.getPedidoId();

        declaracao.setDecisaoRh(ValidationUtil.trimToNull(command.getPedidodeclaracaovalidacao().getValidar()));
        declaracao.setEntrega(command.getPedidodeclaracaovalidacao().getEntregaPorEmail());

        if ("SIM".equalsIgnoreCase(declaracao.getDecisaoRh())) {
            declaracao.setEstado(Estado.A.name());
            if (declaracao.getNumero() == null) {
                var ano = LocalDate.now().getYear();
                declaracao.setAnoNumero(ano);
                declaracao.setNumero(declaracaoRepository.proximoNumero(ano));
            }
            if (pedido != null) {
                pedido.setEtapa("FINALIZADO");
                pedidoRepository.save(pedido);
            }

            ordemServicoWriteService.criar(
                declaracao.getFunId(),
                declaracao.getTiprelId(),
                command.getPedidodeclaracaovalidacao().getTipoOrdemServico());

            if ("SIM".equalsIgnoreCase(declaracao.getEntrega())) {
                enviarNotificacaoDeclaracao(declaracao);
            }
        } else {
            declaracao.setEstado(Estado.I.name());
            if (pedido != null) {
                pedido.setEtapa("FINALIZADO");
                pedidoRepository.save(pedido);
            }
        }

        declaracaoRepository.save(declaracao);

        // Fecha a linha da lista de Validação (pedidos antigos podem não a ter). Depois de um Editar
        // de um pedido já validado, a linha pendente é a do UPDATE.
        validacaoPendente(declaracao)
            .ifPresent(v -> {
                v.setEstado("SIM".equalsIgnoreCase(declaracao.getDecisaoRh()) ? Estado.A : Estado.I);
                validacaoEntityRepository.save(v);
            });

        var mensagem = "SIM".equalsIgnoreCase(declaracao.getDecisaoRh())
            ? "Pedido validado com sucesso."
            : "Pedido rejeitado.";
        return new SuccessResponseDTO(true, declaracao.getUuid().toString(), mensagem, List.of());
    }

    private java.util.Optional<ValidacaoEntity> validacaoPendente(DeclaracaoEntity declaracao) {
        var insert = validacaoEntityRepository.findByReferenciaUuidAndEstadoAndTipoAccaoAndReferenciaName(
            declaracao.getUuid(), Estado.P, TipoAcao.INSERT.name(), Referencia.DECLARACAO.name());
        if (insert.isPresent()) return insert;
        return validacaoEntityRepository.findByReferenciaUuidAndEstadoAndTipoAccaoAndReferenciaName(
            declaracao.getUuid(), Estado.P, TipoAcao.UPDATE.name(), Referencia.DECLARACAO.name());
    }

    /**
     * Editar (folha de transações: "caso já esteja validado deve voltar novamente a validação").
     * Pendente (P): corrige os dados e continua na mesma validação. Validado (A): corrige e volta a
     * validação — fica uma validação UPDATE em P com o detalhe das alterações. Rejeitado ou eliminado
     * não se edita, nem com um pedido de eliminação por decidir.
     */
    @Transactional
    public SuccessResponseDTO editarPedido(EditarPedidoDeclaracaoCommand command) {
        DeclaracaoEntity declaracao = declaracaoPorUuid(command.getId());
        funcionarioRules.garantirEditavel(declaracao.getEstado());
        eliminacaoValidacaoService.garantirSemEliminacaoPendente(declaracao.getUuid(), Referencia.DECLARACAO);

        var req = command.getPedidodeclaracao();
        if (req == null)
            throw IgrpResponseStatusException.badRequest("Indique os dados do pedido.");
        var tipoDeclaracao = tipoDeclaracaoValido(req.getTipoDeclaracao());

        var campos = dossierCampos.declaracao();
        var antes = detalheAlteracoes.capturar(campos, declaracao);
        boolean validado = Estado.A.name().equals(declaracao.getEstado());

        declaracao.setTipoDeclaracao(tipoDeclaracao);
        declaracao.setFinalidade(ValidationUtil.trimToNull(req.getFinalidade()));
        declaracao.setEntidadeDestinado(ValidationUtil.trimToNull(req.getEntidadeDestinado()));
        declaracao.setDataPedido(req.getDataPedido());
        declaracao.setObs(ValidationUtil.trimToNull(req.getObs()));

        PedidoEntity pedido = declaracao.getPedidoId();
        if (validado) {
            // Volta a validação: a decisão anterior deixa de valer (o número da declaração mantém-se).
            declaracao.setEstado(Estado.P.name());
            declaracao.setDecisaoRh(null);
            declaracao.setEntrega(null);
            if (pedido != null) {
                pedido.setEtapa("VALIDACAO");
                pedidoRepository.save(pedido);
            }
        }
        declaracaoRepository.save(declaracao);

        var anexosExistentes = documentoEntityRepository
            .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DECLARACAO.name(), declaracao.getUuid());
        DocumentoMapper.validarAnexos(req.getAnexos());
        var sincronizados = documentoMapper.syncDocumentos(
            anexosExistentes != null ? anexosExistentes : new ArrayList<>(),
            req.getAnexos(),
            TableName.RH_T_DECLARACAO.name(),
            declaracao.getId(),
            declaracao.getUuid(),
            1L,
            declaracao.getFunId());
        if (sincronizados != null && !sincronizados.isEmpty()) {
            sincronizados.forEach(d -> { if (d.getUuid() == null) d.setUuid(UuidCreator.getTimeOrderedEpoch()); });
            documentoEntityRepository.saveAll(sincronizados);
        }

        if (validado) {
            var validacao = new ValidacaoEntity();
            validacao.setTipoAccao(TipoAcao.UPDATE.name());
            validacao.setReferenciaName(Referencia.DECLARACAO.name());
            validacao.setReferenciaId(declaracao.getId());
            validacao.setReferenciaUuid(declaracao.getUuid());
            validacao.setEstado(Estado.P);
            validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
            validacao.setFunId(declaracao.getFunId());
            validacao.setTiprelId(declaracao.getTiprelId());
            validacao = validacaoEntityRepository.save(validacao);
            detalheAlteracoes.congelar(validacao, DossierCampos.T_DECLARACAO, campos, antes,
                detalheAlteracoes.capturar(campos, declaracao));
        }

        var mensagem = validado
            ? "Pedido de declaração alterado e enviado novamente para validação."
            : "Pedido de declaração alterado.";
        return new SuccessResponseDTO(true, declaracao.getUuid().toString(), mensagem, List.of());
    }

    /**
     * Eliminar (folha de transações: "deve passar novamente a validação"). Pendente (P): sai logo.
     * Validado (A): fica um pedido de eliminação para o validador decidir. Rejeitado ou já eliminado:
     * recusado.
     */
    @Transactional
    public Map<String, ?> eliminarPedido(EliminarPedidoDeclaracaoCommand command) {
        DeclaracaoEntity declaracao = declaracaoPorUuid(command.getId());
        if (Estado.E.name().equals(declaracao.getEstado()))
            throw IgrpResponseStatusException.badRequest("Este pedido de declaração já foi eliminado.");
        if (Estado.I.name().equals(declaracao.getEstado()))
            throw IgrpResponseStatusException.badRequest("Um pedido de declaração rejeitado não pode ser eliminado.");
        eliminacaoValidacaoService.garantirSemEliminacaoPendente(declaracao.getUuid(), Referencia.DECLARACAO);

        if (Estado.P.name().equals(declaracao.getEstado()) || Estado.C.name().equals(declaracao.getEstado())) {
            eliminarAgora(declaracao);
            return EliminacaoResposta.de(true, declaracao.getUuid(), null);
        }

        var validacao = eliminacaoValidacaoService.pedir(declaracao.getFunId(), declaracao.getTiprelId(),
            Referencia.DECLARACAO, declaracao.getId(), declaracao.getUuid(),
            DossierCampos.T_DECLARACAO, dossierCampos.declaracao(), declaracao);
        return EliminacaoResposta.de(false, declaracao.getUuid(), validacao);
    }

    @Override
    public Referencia referencia() {
        return Referencia.DECLARACAO;
    }

    /** Eliminação aprovada pelo validador. */
    @Override
    @Transactional
    public void aplicarEliminacao(UUID referenciaUuid) {
        var declaracao = declaracaoRepository.findByUuid(referenciaUuid)
            .orElseThrow(() -> IgrpResponseStatusException.notFound("Pedido de declaração não encontrado: " + referenciaUuid));
        if (!Estado.A.name().equals(declaracao.getEstado()))
            throw IgrpResponseStatusException.badRequest("Este pedido de declaração já não está validado; não pode ser eliminado.");
        eliminarAgora(declaracao);
    }

    private void eliminarAgora(DeclaracaoEntity declaracao) {
        declaracao.setEstado(Estado.E.name());
        declaracaoRepository.save(declaracao);

        var pedido = declaracao.getPedidoId();
        if (pedido != null) {
            pedido.setEstado(Estado.E.name());
            pedido.setEtapa("FINALIZADO");
            pedidoRepository.save(pedido);
        }

        var documentos = documentoEntityRepository
            .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DECLARACAO.name(), declaracao.getUuid());
        if (documentos != null && !documentos.isEmpty()) {
            documentos.forEach(d -> d.setEstado(Estado.E));
            documentoEntityRepository.saveAll(documentos);
        }

        // A validação do registo (INSERT ou UPDATE) ainda por decidir deixa de fazer sentido.
        validacaoPendente(declaracao).ifPresent(v -> {
            v.setEstado(Estado.E);
            validacaoEntityRepository.save(v);
        });
    }

    private void enviarNotificacaoDeclaracao(DeclaracaoEntity declaracao) {
        FuncionarioEntity funcionario = declaracao.getPedidoId().getFunId();
      if (funcionario == null || !StringUtils.hasText(funcionario.getContactos().getFirst().getContacto())) {
            // Log ou lança exceção: não é possível notificar sem email.
            return;
        }

        final String TIPO_NOTIFICACAO = "ENVIO_DECLARACAO"; // Usar uma constante

        var param = paramNotificacaoRepository.findByTipoNotificacao(TIPO_NOTIFICACAO).orElse(null);
        String assunto = (param != null) ? param.getAssunto() : "Sua Declaração foi Emitida";
        String corpo = (param != null) ? param.getCorpo() : "Em anexo, a sua declaração solicitada.";

        NotificacaoEntity notificacao = new NotificacaoEntity();
        notificacao.setTipoNotificacao(TIPO_NOTIFICACAO);
        notificacao.setAssunto(assunto);
        notificacao.setMessage(corpo);
      notificacao.setEmail(funcionario.getContactos().getFirst().getContacto());
        notificacao.setNomeReceptor(funcionario.getNome());
        notificacao.setEstado(EstadoNotificacao.ENVIADO.name());
        notificacao.setDataEnvio(LocalDate.now());
        notificacao.setFunId(funcionario);
        notificacao.setReferenciaName("RH_T_DECLARACAO");
        notificacao.setReferenciaId(declaracao.getId());
        notificacao.setReferenciaUuid(declaracao.getUuid());

        notificacaoRepository.save(notificacao);

        // TODO: Anexar a declaração real ao email. Por agora, só envia o texto.
        emailService.sendEmail(notificacao.getEmail(), notificacao.getAssunto(), notificacao.getMessage());
    }
}
