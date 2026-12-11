-- Declarações (Transversal) — modelos da DARH com marcadores.
-- 1) Número da declaração "NN/DARH/ano": sequência própria, recomeça em 1 em cada ano, atribuída ao validar (SIM).
-- 2) Texto de cada tipo (RH_T_PARAM_DOC_OUTPUT, linha ativa) igual aos modelos Word da DARH, com marcadores.
--    "Assinado por" = nome do signatário na 1.ª linha e o cargo na 2.ª (o template põe "– nome –" e o cargo por baixo).
-- Aplicado em dev a 08/12/2026. Outros ambientes: correr tal como está.

ALTER TABLE RH_T_DECLARACAO ADD (NUMERO NUMBER(6), ANO_NUMERO NUMBER(4));
CREATE UNIQUE INDEX RH_UK_DECLARACAO_NUMERO ON RH_T_DECLARACAO (ANO_NUMERO, NUMERO);

UPDATE RH_T_PARAM_DOC_OUTPUT
   SET TITULO = UNISTR('DECLARA\00C7\00C3O'),
       ASSINADO_POR = 'Tatiana Delgado Barbosa' || CHR(10) || 'Diretora',
       CORPO = UNISTR('Para pedido de cr\00E9dito habita\00E7\00E3o, declara-se que o(a) Sr.(a). <b>${nomeColaborador}</b> pertence ao quadro de pessoal desta Institui\00E7\00E3o, com contrato por ${tipoContrato}, e aufere o vencimento il\00EDquido mensal na categoria de ${vencimento} (<i>${vencimentoExtenso}</i>), dos quais s\00E3o deduzidos os descontos seguintes:')
               || CHR(10) || '${descontos}' || CHR(10)
               || UNISTR('${processoDisciplinar}')
               || CHR(10) || UNISTR('Por ser verdade e nos ter sido solicitada, mandou-se passar a presente declara\00E7\00E3o que vai assinada e autenticada com o carimbo em uso nesta Institui\00E7\00E3o.')
 WHERE TIPO_DOCUMENTO = 'CREDITO_HABITACAO' AND ESTADO = 'A';

UPDATE RH_T_PARAM_DOC_OUTPUT
   SET TITULO = UNISTR('DECLARA\00C7\00C3O'),
       ASSINADO_POR = 'Tatiana Delgado Barbosa' || CHR(10) || 'Diretora',
       CORPO = UNISTR('Para cr\00E9dito banc\00E1rio, declara-se que o(a) Sr.(a). ${nomeColaborador} pertence ao quadro de pessoal desta Institui\00E7\00E3o com contrato por ${tipoContrato} e aufere o vencimento il\00EDquido mensal na categoria de ${vencimento} (<i>${vencimentoExtenso}</i>).')
               || CHR(10) || UNISTR('Mais se declara que atualmente, por estar a exercer o cargo de ${cargo}, na ilha ${ilha}, o(a) mesmo(a) recebe o sal\00E1rio mensal il\00EDquido de ${salarioIliquido} (<i>${salarioIliquidoExtenso}</i>), dos quais s\00E3o deduzidos os descontos seguintes:')
               || CHR(10) || '${descontos}' || CHR(10)
               || '${processoDisciplinar}'
               || CHR(10) || UNISTR('Por ser verdade e nos ter sido solicitada, mandou-se passar a presente declara\00E7\00E3o que vai assinada e autenticada com o carimbo em uso nesta Institui\00E7\00E3o.')
 WHERE TIPO_DOCUMENTO = 'PEDIDO_CREDITO_BANCARIO' AND ESTADO = 'A';

UPDATE RH_T_PARAM_DOC_OUTPUT
   SET TITULO = UNISTR('DECLARA\00C7\00C3O'),
       ASSINADO_POR = 'Tatiana Delgado Barbosa' || CHR(10) || 'Diretora',
       CORPO = UNISTR('Para efeito de visto, declara-se que o(a) Sr.(a) <b>${nomeColaborador}</b>, nascido(a) em ${dataNascimento}, pertence ao quadro de pessoal com contrato por ${tipoContrato} neste Instituto desde ${dataAdmissao}, afeto \00E0 ${direcao}, desempenhando o cargo de ${cargo} e auferindo o vencimento mensal de ${vencimento} (<i>${vencimentoExtenso}</i>), nos quais s\00E3o efetuados os descontos legais.')
               || CHR(10) || UNISTR('Por ser verdade e nos ter sido solicitado, mandou-se passar a presente declara\00E7\00E3o que vai assinada e autenticada com o carimbo em uso nesta institui\00E7\00E3o.')
 WHERE TIPO_DOCUMENTO = 'EFEITO_VISTOS' AND ESTADO = 'A';

UPDATE RH_T_PARAM_DOC_OUTPUT
   SET TITULO = UNISTR('DECLARA\00C7\00C3O'),
       ASSINADO_POR = 'Tatiana Delgado Barbosa' || CHR(10) || 'Diretora',
       CORPO = UNISTR('A pedido do(a) interessada(a) e para efeito de aquisi\00E7\00E3o do d\00EDstico de estacionamento junto da EMEP, declara-se que o(a) Sr.(a) ${nomeColaborador} \00E9 quadro desta institui\00E7\00E3o, e encontra-se colocado(a) na Sede, no Plateau.')
               || CHR(10) || UNISTR('Por ser verdade e nos ter sido solicitado, mandou-se passar a presente declara\00E7\00E3o que vai assinada e autenticada com o carimbo em uso nesta Institui\00E7\00E3o.')
 WHERE TIPO_DOCUMENTO = 'AQUISICAO_DISTICO' AND ESTADO = 'A';

COMMIT;
