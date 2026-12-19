#!/usr/bin/env python3
"""Analisa o .txt do botão Compartilhar diagnóstico do OpenCode Infinite.
Uso: analisar-diagnostico.py <arquivo.txt>
Saída: resumo em português, sem ecoar segredos."""
import re, sys
from pathlib import Path

SECRET = re.compile(r'(?i)(password|senha|authorization|bearer|basic)\b')
RULES = [
    ("acquire enter", "morreu/travou esperando a superfície gráfica (acquire/swapchain) — próximo suspeito: backend GPU/surface, comparar GLES x Vulkan"),
    ("queue.present enter", "morreu/travou no present da fila gráfica — suspeito: driver/backend GPU"),
    ("present worker.run", "morreu/travou no worker de present — suspeito: driver/backend GPU"),
    ("renderer.submit enter", "morreu/travou no submit gráfico — suspeito: driver/backend GPU"),
    ("submit_and_present enter", "morreu/travou em submit/present — suspeito: driver/backend GPU"),
    ("rebuild_renderer_core enter", "parou criando fontes/atlas do renderer — suspeito: fontes/atlas/memória"),
    ("follow_font_families enter", "parou resolvendo famílias de fonte — suspeito: fontes do Android"),
    ("ingest.", "parou no ingest do tick (storage/servidores/rede local/sessão/SSE) — ver stage do tick"),
    ("derive.", "parou no derive do tick"),
    ("react.", "parou no react do tick"),
    ("persist.", "parou no persist do tick (arquivos/sqlite)"),
    ("tick poll sys", "parou num sistema do scheduler do tick — o marco nomeia fase/stage/sistema exato"),
    ("tick poll enter", "parou no poll do tick antes do scheduler"),
    ("poll enter", "parou no poll do app (tick: storage/rede local/sqlite/threads)"),
    ("queue enter", "parou na fila de ações/handlers do frame"),
    ("commit enter", "parou no commit da view (árvore/layout taffy/shaping parley) — suspeito: layout/texto/stack"),
    ("commit2 enter", "parou no segundo commit da view (layout/texto)"),
    ("mounts enter", "parou nos mounts/visible-rows/scroll"),
    ("step_motion enter", "parou no step_motion (animação)"),
    ("paint enter", "parou no paint/instâncias do frame"),
    ("advance_core enter", "parou dentro do advance_core (frame_step do runtime)"),
    ("flush_requests enter", "parou no flush_requests (clipboard/popup/dialog/share)"),
    ("frame_step enter", "parou no frame_step do runtime"),
    ("step_runtime enter", "parou no update/layout/texto do app — suspeito: layout/texto, não GPU"),
    ("draw_ui enter", "parou no layout/texto/desenho da UI — suspeito: layout/texto"),
    ("draw_top enter", "parou desenhando o topo da tela (home/barra Infinite)"),
    ("page.draw", "parou desenhando a página"),
    ("ensure_runtime enter", "parou inicializando o runtime do app"),
    ("new_renderer enter", "parou criando o renderer"),
    ("Renderer::try_new enter", "parou criando o renderer (try_new)"),
    ("renderer.attach_gpu enter", "parou anexando a GPU ao renderer"),
    ("dispatch Frame enter", "parou no dispatch do primeiro frame, antes de desenhar"),
    ("notify_ready_after_draw enter", "desenhou, mas parou avisando que estava pronto (on_ready)"),
]

def main():
    if len(sys.argv) != 2:
        print(__doc__); return 2
    text = Path(sys.argv[1]).read_text(errors="replace")
    lines = [l for l in text.splitlines() if not SECRET.search(l)]
    head = {}
    for l in lines[:12]:
        if ": " in l:
            k, v = l.split(": ", 1); head[k.strip()] = v.strip()
    print("== Cabeçalho ==")
    for k in ("aparelho", "Android", "app", "memória livre/total", "backend GPU", "estágio atual", "sessão anterior"):
        if k in head: print(f"{k}: {head[k]}")

    watchdog = [int(m.group(1)) for l in lines if (m := re.search(r'watchdog t=(\d+)s', l))]
    markers = [re.sub(r'^\[[^\]]+\]\s*', '', l).strip() for l in lines
               if 'watchdog t=' not in l and not l.startswith(('sessão anterior:', 'estágio atual:')) and ('enter' in l or 'exit' in l or 'frame.first' in l or 'morreu' in l)]
    opened = any('frame.first.presented' in l or 'notify_ready_after_draw exit' in l for l in lines)
    death = head.get("sessão anterior", "")
    died = "morreu" in death

    print("\n== Leitura ==")
    if opened:
        print("A interface apresentou frame (abriu). Se a home/barra apareceu, a fase 4 fecha com a primeira conversa free.")
    elif watchdog and max(watchdog) >= 28 and not died:
        print(f"Watchdog chegou a {max(watchdog)}s sem aviso de morte: parece TRAVA (processo vivo), não fechamento.")
    elif died:
        print(f"Processo morreu: {death}.")
        if watchdog: print(f"Último heartbeat do watchdog: t={max(watchdog)}s.")
    elif watchdog:
        print(f"Sem frame apresentado; último heartbeat t={max(watchdog)}s (inconclusivo sem o aviso de sessão).")
    else:
        print("Sem watchdog/frame no arquivo: conferir se os logs foram limpos antes do teste.")

    # último enter sem exit correspondente
    open_enters = []
    for m in markers:
        if m.endswith(" enter") or " enter (" in m:
            open_enters.append(m)
        elif " exit" in m:
            base = m.split(" exit")[0]
            open_enters = [e for e in open_enters if not e.startswith(base)]
    if open_enters and not opened:
        last = open_enters[-1]
        print(f"Última etapa aberta sem fechar: {last}")
        for needle, msg in RULES:
            if needle in last:
                print(f"Interpretação: {msg}."); break
    mem = head.get("memória livre/total", "")
    if m := re.match(r'(\d+)M', mem):
        if int(m.group(1)) < 700:
            print(f"Atenção: memória livre baixa ({mem}) — kill por memória entra na lista.")
    # perf1: linhas agregadas do perf-frame.log, ex.:
    # [epoch] perf janela=5.0s frames=300 fps_ativo=59.8
    #   intervalo[media=16.70ms p95=17.10ms max=33.00ms]
    #   nativeFrame[media=3.20ms p95=5.10ms max=9.00ms]
    perf_re = re.compile(
        r'perf janela=([\d.]+)s frames=(\d+) fps_ativo=([\d.]+) '
        r'intervalo\[media=([\d.]+)ms p95=([\d.]+)ms max=([\d.]+)ms\] '
        r'nativeFrame\[media=([\d.]+)ms p95=([\d.]+)ms max=([\d.]+)ms\]')
    perf = [tuple(float(x) for x in m.groups()) for l in lines
            if (m := perf_re.search(l))]
    if perf:
        total_frames = int(sum(p[1] for p in perf))
        # fps ponderado pelo tempo ativo aproximado de cada janela
        # (intervalos ~= frames-1, vezes a média do intervalo).
        active = [max(p[1] - 1, 0) * p[3] / 1000.0 for p in perf]
        fps_w = (sum(a * p[2] for a, p in zip(active, perf)) / sum(active)
                 if sum(active) > 0 else 0.0)
        native_p95 = sorted(p[7] for p in perf)
        mid = len(native_p95) // 2
        native_p95_med = (native_p95[mid] if len(native_p95) % 2
                          else (native_p95[mid - 1] + native_p95[mid]) / 2)
        print("\n== Fluidez (perf-frame.log) ==")
        print(f"Janelas: {len(perf)} | frames amostrados: {total_frames} | "
              f"fps ativo ponderado: {fps_w:.1f}")
        print(f"nativeFrame p95 (mediana das janelas): {native_p95_med:.2f}ms | "
              f"pior p95: {max(native_p95):.2f}ms | "
              f"pior frame: {max(p[8] for p in perf):.2f}ms")
        print(f"Intervalo entre frames p95 (pior janela): "
              f"{max(p[4] for p in perf):.2f}ms | maior intervalo: "
              f"{max(p[5] for p in perf):.2f}ms")
        if native_p95_med <= 8:
            print("Leitura: custo de CPU por frame baixo (p95 <= 8ms); "
                  "se ainda parecer travado, o gargalo tende a ser "
                  "GPU/compositor ou ritmo de redraw, não o cálculo da UI.")
        elif native_p95_med <= 16.7:
            print("Leitura: custo de CPU por frame dentro do orçamento de "
                  "60fps (p95 <= 16,7ms), mas sem muita folga.")
        else:
            print("Leitura: custo de CPU por frame acima do orçamento de "
                  "60fps (p95 > 16,7ms) — lag de CPU confirmado por número.")
        print("Ressalva: fps_ativo só mede fluidez durante rolagem/animação "
              "contínua; em tela parada a UI desenha sob demanda e o fps "
              "cai sem ser lag. O nativeFrame é a medida mais limpa.")
    crash = [l.strip() for l in lines if "CRASH NATIVO" in l or "PANIC" in l]
    if crash:
        print("\n== Crash nativo/panic ==")
        for l in crash[-4:]: print("-", l)
    for name in ("last-exit.bin", "skip-restore.bin", "gpu-backend.txt"):
        hits = [l.strip() for l in lines if name in l and ("existe:" in l or "conteúdo bruto" in l or "valor interpretado" in l)]
        if hits:
            print(f"\n== {name} ==")
            for l in hits[:12]: print("-", l)
    if markers:
        print("\n== Últimos marcos ==")
        for m in markers[-8:]: print("-", m)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
