-- =====================================================================================
-- SOAT — correções pendentes na base de dados (para a equipa da BD). NÃO EXECUTADO.
-- Levantamento de 15/12/2026, comparando RH_PK_GERA_SOAT_DB, RH_T_SOAT, RH_T_SOAT_DETALHE
-- e RH_V_SOAT com a especificação PROCESSAMENTO SALARIAL, 3.6.
--
-- Sem os pontos 1 e 2 não é possível criar nem restaurar um SOAT.
-- =====================================================================================

-- -------------------------------------------------------------------------------------
-- 1. Colunas obrigatórias que o package deixa vazias (ORA-01400 ao criar)
-- -------------------------------------------------------------------------------------
-- RH_T_SOAT: um SOAT junta todos os processamentos do mês, logo não tem um PRSALS_ID único.
ALTER TABLE RH_T_SOAT MODIFY (PRSALS_ID NULL);
ALTER TABLE RH_T_SOAT MODIFY (USER_REGISTO_ID NULL);

-- RH_T_SOAT_DETALHE: os valores manuais (_MAN) só existem depois de o RH alterar; PR_REM_ID
-- não existe para quem está no estrangeiro (3.º ciclo do package).
ALTER TABLE RH_T_SOAT_DETALHE MODIFY (NU_TRAB_MAN NULL);
ALTER TABLE RH_T_SOAT_DETALHE MODIFY (VL_REMUN_MAN NULL);
ALTER TABLE RH_T_SOAT_DETALHE MODIFY (PR_REM_ID NULL);
ALTER TABLE RH_T_SOAT_DETALHE MODIFY (USER_REGISTO_ID NULL);
ALTER TABLE RH_T_SOAT_DETALHE MODIFY (DIR_SERV_ID NULL);

-- -------------------------------------------------------------------------------------
-- 2. RH_PK_GERA_SOAT_DB (a corrigir por quem mantém o package)
-- -------------------------------------------------------------------------------------
-- 2.1 REGISTAR_LISTA_SOAT, quando o SOAT do mês já existe (é o caso do RESTAURAR, que só apaga
--     o detalhe): V_SOAT_ID fica NULL e o INSERT do detalhe falha. Falta o ELSE:
--
--       IF V_COUNT_SOAT = 0 THEN
--         ... INSERT INTO RH_T_SOAT ... RETURN ID INTO V_SOAT_ID;
--       ELSE
--         SELECT ID INTO V_SOAT_ID FROM RH_T_SOAT
--          WHERE ANO_REFERENTE = P_ANO AND MES_REFERENTE = P_MES;
--       END IF;
--
-- 2.2 Ciclo dos processamentos: "ID NOT IN (SELECT PRSALS_ID FROM RH_T_SOAT)" não devolve
--     nenhuma linha se existir um PRSALS_ID a NULL (e passa a existir com o ponto 1).
--     Retirar a condição: os repetidos já são evitados pela contagem por PR_REM_ID.
--
-- 2.3 RESTAURAR com o SOAT finalizado (ESTADO = 'F') não apaga mas chama na mesma o registo.
--     Deve devolver P_MSG e sair. (O backend já recusa o pedido antes de chegar aqui.)
--
-- 2.4 NU_TRAB_AUTO está fixo em 30. Falta calcular os dias efetivamente trabalhados.
--
-- 2.5 A especificação chama CRIAR à procedure; o backend usa o nome real, REGISTAR_LISTA_SOAT.

-- -------------------------------------------------------------------------------------
-- 3. Dados Seguro: telemóvel (pedido na especificação, sem coluna)
-- -------------------------------------------------------------------------------------
ALTER TABLE RH_T_DADOS_INSTITUICAO ADD (TELEMOVEL NUMBER);

-- -------------------------------------------------------------------------------------
-- 4. RH_V_SOAT
-- -------------------------------------------------------------------------------------
-- 4.1 SITUACAO vem sempre NULL. O ficheiro da seguradora exige I (incluir), E (excluir),
--     A (alterar) ou M (manter), por comparação com o SOAT do mês anterior.
--
-- 4.2 As ligações a mobilidade, direção e contrato são obrigatórias: um colaborador sem
--     mobilidade ativa aparece nos Detalhes mas não sai no ficheiro. Usar LEFT JOIN.
--
-- DIAS_TRAB_SEMANA também vem NULL, mas o backend já calcula 44 * dias / 30.

-- -------------------------------------------------------------------------------------
-- 5. Retribuição anual mínima (12 x salário mínimo nacional)
-- -------------------------------------------------------------------------------------
-- Não foi encontrado onde está parametrizado o salário mínimo. Enquanto não existir, o
-- backend não valida esta regra.
