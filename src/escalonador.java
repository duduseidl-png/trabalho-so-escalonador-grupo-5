import java.util.*;

/**
 * Simulador de Escalonamento Round Robin com Feedback
 * Disciplina: Sistemas Operacionais
 *
 * Implementado sem orientação a objetos (sem classes de domínio).
 * Usa arrays paralelos para representar os PCBs (Process Control Blocks).
 */
public class escalonador {

    // =========================================================
    // CONSTANTES DE STATUS DO PROCESSO
    // =========================================================
    static final int STATUS_NOVO        = 0;
    static final int STATUS_PRONTO      = 1;
    static final int STATUS_EXECUTANDO  = 2;
    static final int STATUS_BLOQUEADO   = 3;
    static final int STATUS_FINALIZADO  = 4;

    // =========================================================
    // CONSTANTES DE PRIORIDADE
    // =========================================================
    static final int PRIO_ALTA  = 0;
    static final int PRIO_BAIXA = 1;

    // =========================================================
    // CONSTANTES DE DISPOSITIVOS DE I/O
    // =========================================================
    static final int IO_NENHUM     = 0;
    static final int IO_DISCO      = 1;
    static final int IO_FITA       = 2;
    static final int IO_IMPRESSORA = 3;

    // =========================================================
    // CONFIGURAÇÕES DA SIMULAÇÃO
    // =========================================================
    static final int MAX_PROCESSOS = 20;
    static final int QUANTUM       = 3;   // fatia de tempo
    static final int NUM_PROCESSOS = 5;
    static final long SEED         = 42;

    // Tempos de I/O por dispositivo (em unidades de tempo)
    static final int TEMPO_IO_DISCO      = 4;
    static final int TEMPO_IO_FITA       = 6;
    static final int TEMPO_IO_IMPRESSORA = 5;

    // =========================================================
    // PCB — arrays paralelos (substituem struct/objeto)
    // =========================================================
    static int[]    pcbPid           = new int[MAX_PROCESSOS];
    static int[]    pcbPpid          = new int[MAX_PROCESSOS];
    static int[]    pcbStatus        = new int[MAX_PROCESSOS];
    static int[]    pcbPrioridade    = new int[MAX_PROCESSOS];
    static int[]    pcbTempoRestante = new int[MAX_PROCESSOS];
    static int[]    pcbProximoIO     = new int[MAX_PROCESSOS];
    static int[]    pcbTempoIO       = new int[MAX_PROCESSOS];
    static int[]    pcbTempoChegada  = new int[MAX_PROCESSOS];
    // Métricas por processo
    static int[]    pcbTempoInicio   = new int[MAX_PROCESSOS];
    static int[]    pcbTempoFim      = new int[MAX_PROCESSOS];
    static int[]    pcbTempoEspera   = new int[MAX_PROCESSOS];
    static int[]    pcbNumPreempcoes = new int[MAX_PROCESSOS];
    static int      totalProcessos   = 0;

    // =========================================================
    // FILAS (implementadas como arrays circulares simples)
    // =========================================================
    static final int TAMANHO_FILA = MAX_PROCESSOS * 4;

    // Fila de Alta Prioridade
    static int[] filaAlta     = new int[TAMANHO_FILA];
    static int   filaAltaIni  = 0;
    static int   filaAltaFim  = 0;
    static int   filaAltaTam  = 0;

    // Fila de Baixa Prioridade
    static int[] filaBaixa    = new int[TAMANHO_FILA];
    static int   filaBaixaIni = 0;
    static int   filaBaixaFim = 0;
    static int   filaBaixaTam = 0;

    // Fila de I/O — índices de processos esperando I/O
    static int[] filaIO       = new int[TAMANHO_FILA];
    static int   filaIOTam    = 0;
    // Tempo restante de I/O para cada processo na fila de I/O
    static int[] filaIOTempoRestante = new int[TAMANHO_FILA];

    // =========================================================
    // LOG DA LINHA DO TEMPO
    // =========================================================
    static final int MAX_EVENTOS = 500;
    static String[]  eventos     = new String[MAX_EVENTOS];
    static int       numEventos  = 0;

    // =========================================================
    // MÉTRICAS GLOBAIS
    // =========================================================
    static int totalPreempcoes = 0;
    static int totalEventosIO  = 0;
    static int tempoOcioso     = 0;

    // =========================================================
    // MAIN
    // =========================================================
    public static void main(String[] args) {
        Random rand = new Random(SEED);

        registrarEvento("[config] quantum=" + QUANTUM
                + " | processos=" + NUM_PROCESSOS
                + " | seed=" + SEED);

        inicializarProcessos(rand);
        simular();
        imprimirLinhaDoTempo();
        imprimirResumoFinal();
    }

    // =========================================================
    // INICIALIZAÇÃO DOS PROCESSOS
    // =========================================================
    static void inicializarProcessos(Random rand) {
        String[] nomesIO = {"NENHUM", "DISCO", "FITA", "IMPRESSORA"};

        for (int i = 0; i < NUM_PROCESSOS; i++) {
            int idx = totalProcessos++;

            pcbPid[idx]           = idx + 1;
            pcbPpid[idx]          = (idx == 0) ? 0 : (rand.nextInt(idx) + 1);
            pcbStatus[idx]        = STATUS_NOVO;
            pcbPrioridade[idx]    = PRIO_ALTA;           // novos entram em ALTA
            pcbTempoRestante[idx] = rand.nextInt(10) + 5; // 5 a 14 unidades de CPU
            pcbTempoChegada[idx]  = i * 2;               // chegam em t=0,2,4,...
            pcbTempoInicio[idx]   = -1;
            pcbTempoFim[idx]      = -1;
            pcbTempoEspera[idx]   = 0;
            pcbNumPreempcoes[idx] = 0;

            // Sorteia dispositivo de I/O (0=nenhum, 1=disco, 2=fita, 3=impressora)
            int io = rand.nextInt(4);
            pcbProximoIO[idx] = io;
            if (io == IO_DISCO)           pcbTempoIO[idx] = TEMPO_IO_DISCO;
            else if (io == IO_FITA)       pcbTempoIO[idx] = TEMPO_IO_FITA;
            else if (io == IO_IMPRESSORA) pcbTempoIO[idx] = TEMPO_IO_IMPRESSORA;
            else                          pcbTempoIO[idx] = 0;

            registrarEvento("[init] P" + pcbPid[idx]
                    + " criado | PPID=" + pcbPpid[idx]
                    + " | CPU=" + pcbTempoRestante[idx]
                    + " | IO=" + nomesIO[io]
                    + " | chega t=" + pcbTempoChegada[idx]);
        }
    }

    // =========================================================
    // LOOP PRINCIPAL DA SIMULAÇÃO
    // =========================================================
    static void simular() {
        int tempo = 0;
        int finalizados = 0;

        while (finalizados < totalProcessos) {
            // 1. Mover processos que chegaram neste tempo para fila ALTA
            finalizados += moverNovosProcessos(tempo);

            // 2. Atualizar filas de I/O (decrementar tempo de bloqueio)
            atualizarFilasIO(tempo);

            // 3. Selecionar próximo processo
            int idx = -1;

            if (filaAltaTam > 0) {
                idx = removerDaFilaAlta();
            } else if (filaBaixaTam > 0) {
                idx = removerDaFilaBaixa();
            } else {
                // CPU ociosa
                registrarEvento("[t=" + fmt(tempo) + "] CPU ociosa");
                tempoOcioso++;
                tempo++;
                continue;
            }

            // 4. Executar processo por até um quantum
            pcbStatus[idx] = STATUS_EXECUTANDO;
            if (pcbTempoInicio[idx] == -1) {
                pcbTempoInicio[idx] = tempo;
            }

            int tempoExec = Math.min(QUANTUM, pcbTempoRestante[idx]);
            registrarEvento("[t=" + fmt(tempo) + "] CPU executa P"
                    + pcbPid[idx] + " por " + tempoExec + " unidade(s)"
                    + " | restante=" + pcbTempoRestante[idx]);

            // Simula a execução unidade por unidade
            int tempoUsado = 0;
            boolean bloqueouIO = false;
            boolean finalizou  = false;

            for (int u = 0; u < tempoExec; u++) {
                pcbTempoRestante[idx]--;
                tempo++;
                tempoUsado++;

                // Verifica se finalizou
                if (pcbTempoRestante[idx] == 0) {
                    finalizou = true;
                    break;
                }

                // Verifica se precisa de I/O (simplificado: solicita no meio da execução
                // se passou metade do quantum e tem I/O pendente)
                if (pcbProximoIO[idx] != IO_NENHUM && u == tempoExec - 1 && !finalizou) {
                    // Solicita I/O ao final do quantum (antes da preempção)
                    bloqueouIO = true;
                    break;
                }
            }

            // 5. Tratar resultado da execução
            if (finalizou) {
                pcbStatus[idx]   = STATUS_FINALIZADO;
                pcbTempoFim[idx] = tempo;
                finalizados++;
                registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[idx] + " FINALIZADO"
                        + " | turnaround=" + (pcbTempoFim[idx] - pcbTempoChegada[idx]));

            } else if (bloqueouIO) {
                pcbStatus[idx] = STATUS_BLOQUEADO;
                int disp = pcbProximoIO[idx];
                String nomeDisp = nomeIO(disp);
                registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[idx]
                        + " solicitou I/O " + nomeDisp
                        + " por " + pcbTempoIO[idx] + " unidade(s)");
                totalEventosIO++;
                inserirNaFilaIO(idx, tempo);
                // Remove o I/O para não repetir
                pcbProximoIO[idx] = IO_NENHUM;

            } else {
                // Preempção por fim de quantum
                pcbStatus[idx] = STATUS_PRONTO;
                pcbNumPreempcoes[idx]++;
                totalPreempcoes++;
                registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[idx]
                        + " sofreu preempção → fila BAIXA");
                inserirNaFilaBaixa(idx);
            }
        }

        registrarEvento("[fim] Simulação encerrada em t=" + fmt(tempo));
    }

    // =========================================================
    // MOVER NOVOS PROCESSOS PARA FILA ALTA
    // =========================================================
    static int moverNovosProcessos(int tempo) {
        int count = 0;
        for (int i = 0; i < totalProcessos; i++) {
            if (pcbStatus[i] == STATUS_NOVO && pcbTempoChegada[i] <= tempo) {
                pcbStatus[i] = STATUS_PRONTO;
                inserirNaFilaAlta(i);
                registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[i] + " criado → fila ALTA");
            }
            if (pcbStatus[i] == STATUS_FINALIZADO) count++;
        }
        return count;
    }

    // =========================================================
    // ATUALIZAR FILAS DE I/O
    // =========================================================
    static void atualizarFilasIO(int tempo) {
        for (int i = 0; i < filaIOTam; i++) {
            filaIOTempoRestante[i]--;
            if (filaIOTempoRestante[i] <= 0) {
                int idx = filaIO[i];
                int disp = pcbProximoIO[idx]; // já foi zerado, usamos backup
                // Descobre dispositivo pelo tempo usado (heurística)
                String retorno;
                // Regra de retorno: disco → baixa, fita → alta, impressora → alta
                if (filaIOTempoRestante[i] == 0 || filaIOTempoRestante[i] < 0) {
                    // determina fila de retorno por tempo de I/O original
                    int tempoOriginal = pcbTempoIO[idx];
                    if (tempoOriginal == TEMPO_IO_DISCO) {
                        // disco → fila baixa
                        pcbStatus[idx] = STATUS_PRONTO;
                        inserirNaFilaBaixa(idx);
                        retorno = "BAIXA";
                        registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[idx]
                                + " retornou do I/O → fila " + retorno);
                    } else {
                        // fita ou impressora → fila alta
                        pcbStatus[idx] = STATUS_PRONTO;
                        inserirNaFilaAlta(idx);
                        retorno = "ALTA";
                        registrarEvento("[t=" + fmt(tempo) + "] P" + pcbPid[idx]
                                + " retornou do I/O → fila " + retorno);
                    }
                    // Remove da fila de I/O (compactar)
                    for (int j = i; j < filaIOTam - 1; j++) {
                        filaIO[j]              = filaIO[j + 1];
                        filaIOTempoRestante[j] = filaIOTempoRestante[j + 1];
                    }
                    filaIOTam--;
                    i--; // rever índice após remoção
                }
            }
        }
    }

    // =========================================================
    // OPERAÇÕES DE FILA — ALTA PRIORIDADE
    // =========================================================
    static void inserirNaFilaAlta(int idx) {
        filaAlta[filaAltaFim] = idx;
        filaAltaFim = (filaAltaFim + 1) % TAMANHO_FILA;
        filaAltaTam++;
    }

    static int removerDaFilaAlta() {
        int idx = filaAlta[filaAltaIni];
        filaAltaIni = (filaAltaIni + 1) % TAMANHO_FILA;
        filaAltaTam--;
        return idx;
    }

    // =========================================================
    // OPERAÇÕES DE FILA — BAIXA PRIORIDADE
    // =========================================================
    static void inserirNaFilaBaixa(int idx) {
        filaBaixa[filaBaixaFim] = idx;
        filaBaixaFim = (filaBaixaFim + 1) % TAMANHO_FILA;
        filaBaixaTam++;
    }

    static int removerDaFilaBaixa() {
        int idx = filaBaixa[filaBaixaIni];
        filaBaixaIni = (filaBaixaIni + 1) % TAMANHO_FILA;
        filaBaixaTam--;
        return idx;
    }

    // =========================================================
    // OPERAÇÕES DE FILA DE I/O
    // =========================================================
    static void inserirNaFilaIO(int idx, int tempo) {
        filaIO[filaIOTam]              = idx;
        filaIOTempoRestante[filaIOTam] = pcbTempoIO[idx];
        filaIOTam++;
    }

    // =========================================================
    // UTILITÁRIOS
    // =========================================================
    static String nomeIO(int io) {
        switch (io) {
            case IO_DISCO:      return "DISCO";
            case IO_FITA:       return "FITA";
            case IO_IMPRESSORA: return "IMPRESSORA";
            default:            return "NENHUM";
        }
    }

    static String nomeStatus(int s) {
        switch (s) {
            case STATUS_NOVO:       return "NOVO";
            case STATUS_PRONTO:     return "PRONTO";
            case STATUS_EXECUTANDO: return "EXECUTANDO";
            case STATUS_BLOQUEADO:  return "BLOQUEADO";
            case STATUS_FINALIZADO: return "FINALIZADO";
            default:                return "?";
        }
    }

    /** Formata tempo com 3 dígitos: 0 → "000", 37 → "037" */
    static String fmt(int t) {
        return String.format("%03d", t);
    }

    // =========================================================
    // REGISTRO DE EVENTOS
    // =========================================================
    static void registrarEvento(String msg) {
        if (numEventos < MAX_EVENTOS) {
            eventos[numEventos++] = msg;
        }
    }

    // =========================================================
    // SAÍDA — LINHA DO TEMPO
    // =========================================================
    static void imprimirLinhaDoTempo() {
        System.out.println("\n========== LINHA DO TEMPO ==========");
        for (int i = 0; i < numEventos; i++) {
            System.out.println(eventos[i]);
        }
    }

    // =========================================================
    // SAÍDA — RESUMO FINAL E MÉTRICAS
    // =========================================================
    static void imprimirResumoFinal() {
        System.out.println("\n========== RESUMO FINAL ==========");

        int tempoTotal     = 0;
        int somaTurnaround = 0;
        int somaEspera     = 0;
        int finalizados    = 0;

        for (int i = 0; i < totalProcessos; i++) {
            if (pcbTempoFim[i] > tempoTotal) tempoTotal = pcbTempoFim[i];
            if (pcbStatus[i] == STATUS_FINALIZADO) {
                int turnaround = pcbTempoFim[i] - pcbTempoChegada[i];
                int espera     = turnaround - (pcbTempoRestante[i]); // já zerado
                somaTurnaround += turnaround;
                somaEspera     += Math.max(0, pcbTempoInicio[i] - pcbTempoChegada[i]);
                finalizados++;
            }
        }

        System.out.println("Processos finalizados : " + finalizados + "/" + totalProcessos);
        System.out.println("Tempo total simulado  : " + tempoTotal);
        System.out.println("Quantum utilizado     : " + QUANTUM);
        System.out.println("Total de preempções   : " + totalPreempcoes);
        System.out.println("Eventos de I/O        : " + totalEventosIO
                + " (Disco=" + TEMPO_IO_DISCO
                + ", Fita=" + TEMPO_IO_FITA
                + ", Impressora=" + TEMPO_IO_IMPRESSORA + ")");
        System.out.println("Tempo de CPU ociosa   : " + tempoOcioso);

        double percOciosa = tempoTotal > 0 ? (tempoOcioso * 100.0 / tempoTotal) : 0;
        System.out.printf("Percentual CPU ociosa : %.1f%%%n", percOciosa);

        if (finalizados > 0) {
            System.out.printf("Tempo médio de espera : %.2f%n", somaEspera / (double) finalizados);
        }

        System.out.println("\n--- Detalhes por Processo ---");
        System.out.printf("%-5s %-5s %-12s %-10s %-11s %-10s%n",
                "PID", "PPID", "Status", "Chegada", "Preempções", "Fim");
        for (int i = 0; i < totalProcessos; i++) {
            System.out.printf("%-5d %-5d %-12s %-10d %-11d %-10s%n",
                    pcbPid[i],
                    pcbPpid[i],
                    nomeStatus(pcbStatus[i]),
                    pcbTempoChegada[i],
                    pcbNumPreempcoes[i],
                    pcbTempoFim[i] == -1 ? "-" : String.valueOf(pcbTempoFim[i]));
        }
    }
}
