(() => {
    'use strict';

    const API_BASE = '/api/analysis';
    const MAX_IMAGE_BYTES = 10 * 1024 * 1024; // igual ao spring.servlet.multipart.max-file-size
    const ACCEPTED_TYPES = ['image/png', 'image/jpeg', 'image/webp', 'image/heic', 'image/heif'];

    const el = {
        input:           document.getElementById('nickInput'),
        button:          document.getElementById('analyzeBtn'),
        results:         document.getElementById('results'),
        errorBox:        document.getElementById('errorBox'),
        errorMessage:    document.getElementById('errorMessage'),
        playerNick:      document.getElementById('playerNick'),
        sourceBadge:     document.getElementById('sourceBadge'),
        agentPlayed:     document.getElementById('agentPlayed'),
        kills:           document.getElementById('kills'),
        deaths:          document.getElementById('deaths'),
        kdRatio:         document.getElementById('kdRatio'),
        headshot:          document.getElementById('headshot'),
        headshotBar:       document.getElementById('headshotBar'),
        contingencyNotice: document.getElementById('contingencyNotice'),
        tipsList:          document.getElementById('tipsList'),
        analysisDate:      document.getElementById('analysisDate'),
        // Histórico
        historySection:    document.getElementById('historySection'),
        historyCount:      document.getElementById('historyCount'),
        historyList:       document.getElementById('historyList'),
        // Upload
        dropzone:        document.getElementById('dropzone'),
        fileInput:       document.getElementById('fileInput'),
        dropzoneEmpty:   document.getElementById('dropzoneEmpty'),
        dropzonePreview: document.getElementById('dropzonePreview'),
        previewImg:      document.getElementById('previewImg'),
        previewName:     document.getElementById('previewName'),
        previewSize:     document.getElementById('previewSize'),
        removeImageBtn:  document.getElementById('removeImageBtn'),
        imageButton:     document.getElementById('analyzeImageBtn'),
    };

    let selectedFile = null;
    let previewUrl = null;
    let busy = false;

    // ===================== Eventos: busca por nick =====================
    el.button.addEventListener('click', analyzeByNick);
    el.input.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') el.button.click();
    });

    // ===================== Eventos: upload de print =====================
    el.dropzone.addEventListener('click', (e) => {
        if (busy || selectedFile || e.target === el.removeImageBtn) return;
        el.fileInput.click();
    });
    el.dropzone.addEventListener('keydown', (e) => {
        if ((e.key === 'Enter' || e.key === ' ') && !selectedFile) {
            e.preventDefault();
            el.fileInput.click();
        }
    });
    el.fileInput.addEventListener('change', () => {
        if (el.fileInput.files.length) setImage(el.fileInput.files[0]);
        el.fileInput.value = ''; // permite re-selecionar o mesmo arquivo
    });

    // Drag & Drop
    ['dragenter', 'dragover'].forEach((type) => el.dropzone.addEventListener(type, (e) => {
        e.preventDefault();
        if (!busy) el.dropzone.classList.add('dragover');
    }));
    ['dragleave', 'dragend'].forEach((type) => el.dropzone.addEventListener(type, (e) => {
        if (!el.dropzone.contains(e.relatedTarget)) el.dropzone.classList.remove('dragover');
    }));
    el.dropzone.addEventListener('drop', (e) => {
        e.preventDefault();
        el.dropzone.classList.remove('dragover');
        if (busy) return;
        const file = e.dataTransfer?.files?.[0];
        if (file) setImage(file);
    });
    // Evita que soltar a imagem fora da dropzone abra o arquivo no navegador
    ['dragover', 'drop'].forEach((type) => window.addEventListener(type, (e) => e.preventDefault()));

    // Ctrl + V em qualquer lugar da página
    window.addEventListener('paste', (e) => {
        if (busy) return;
        const items = Array.from(e.clipboardData?.items || []);
        const imageItem = items.find((item) => item.kind === 'file' && item.type.startsWith('image/'));
        if (!imageItem) return; // texto comum: deixa colar normalmente (ex.: no campo de nick)

        e.preventDefault();
        const blob = imageItem.getAsFile();
        if (!blob) return;
        const ext = (blob.type.split('/')[1] || 'png').replace('jpeg', 'jpg');
        const file = new File([blob], `print-colado-${Date.now()}.${ext}`, { type: blob.type });
        setImage(file);
        flashDropzone();
    });

    el.removeImageBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        clearImage();
    });
    el.imageButton.addEventListener('click', analyzeByScreenshot);

    // ===================== Fluxo: análise por nick =====================
    async function analyzeByNick() {
        const nick = el.input.value.trim();
        if (!nick) {
            showError('Digite o nick do jogador antes de analisar.');
            el.input.focus();
            return;
        }

        // encodeURIComponent é essencial: o '#' do Riot ID vira %23
        await runAnalysis(el.button, 'Analisar', 'nick', () =>
            fetch(`${API_BASE}/${encodeURIComponent(nick)}`, {
                method: 'POST',
                headers: { 'Accept': 'application/json' },
            }));
    }

    // ===================== Fluxo: análise por print =====================
    async function analyzeByScreenshot() {
        if (!selectedFile) {
            showError('Selecione, arraste ou cole (Ctrl + V) um print antes de analisar.');
            return;
        }

        const formData = new FormData();
        formData.append('image', selectedFile, selectedFile.name);
        const nick = el.input.value.trim();
        if (nick) formData.append('playerNick', nick);

        // Não definir Content-Type: o navegador gera o boundary do multipart automaticamente
        await runAnalysis(el.imageButton, 'Analisar Print com IA', 'print', () =>
            fetch(`${API_BASE}/screenshot`, {
                method: 'POST',
                headers: { 'Accept': 'application/json' },
                body: formData,
            }));
    }

    /** Fluxo comum: loading -> fetch -> render/erro -> remove loading. */
    async function runAnalysis(button, label, source, doFetch) {
        if (busy) return;
        hideError();
        el.results.classList.add('hidden');
        setLoading(button, label, true);

        try {
            const response = await doFetch();
            if (!response.ok) {
                throw new Error(await extractErrorMessage(response));
            }
            renderResults(await response.json(), source);
            loadHistory();
        } catch (err) {
            const message = err instanceof TypeError
                ? 'Não foi possível conectar ao servidor. Verifique se a API está rodando.'
                : err.message;
            showError(message);
        } finally {
            setLoading(button, label, false);
        }
    }

    // ===================== Imagem selecionada =====================
    function setImage(file) {
        if (!ACCEPTED_TYPES.includes(file.type)) {
            showError(`Formato não suportado (${file.type || 'desconhecido'}). Use PNG, JPG, WEBP ou HEIC.`);
            return;
        }
        if (file.size > MAX_IMAGE_BYTES) {
            showError(`Imagem muito grande (${formatBytes(file.size)}). O limite é de 10 MB.`);
            return;
        }

        hideError();
        selectedFile = file;
        if (previewUrl) URL.revokeObjectURL(previewUrl);
        previewUrl = URL.createObjectURL(file);

        el.previewImg.src = previewUrl;
        el.previewName.textContent = file.name;
        el.previewSize.textContent = formatBytes(file.size);
        el.dropzoneEmpty.classList.add('hidden');
        el.dropzonePreview.classList.remove('hidden');
        el.dropzone.classList.add('has-image');
        el.imageButton.disabled = false;
    }

    function clearImage() {
        selectedFile = null;
        if (previewUrl) URL.revokeObjectURL(previewUrl);
        previewUrl = null;

        el.previewImg.removeAttribute('src');
        el.dropzonePreview.classList.add('hidden');
        el.dropzoneEmpty.classList.remove('hidden');
        el.dropzone.classList.remove('has-image');
        el.imageButton.disabled = true;
    }

    function flashDropzone() {
        el.dropzone.classList.remove('pasted');
        void el.dropzone.offsetWidth; // reinicia a animação
        el.dropzone.classList.add('pasted');
        el.dropzone.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }

    // ===================== Renderização =====================
    function renderResults(data, source) {
        const kills = Number(data.kills) || 0;
        const deaths = Number(data.deaths) || 0;
        const hs = Number(data.headshotPercentage) || 0;
        const kd = deaths === 0 ? kills : kills / deaths;

        el.playerNick.textContent = data.playerNick ?? '—';
        el.sourceBadge.textContent = source === 'print'
            ? 'VIA PRINT'
            : source === 'history'
                ? 'HISTÓRICO'
                : 'VIA NICK';
        el.agentPlayed.textContent = data.agentPlayed ?? 'Desconhecido';
        el.kills.textContent = kills;
        el.deaths.textContent = deaths;

        el.kdRatio.textContent = kd.toFixed(2);
        el.kdRatio.classList.toggle('good', kd >= 1);
        el.kdRatio.classList.toggle('bad', kd < 1);

        el.headshot.textContent = hs.toFixed(1);
        el.headshotBar.style.width = '0';

        el.analysisDate.textContent = data.createdAt
            ? new Date(data.createdAt).toLocaleString('pt-BR')
            : '';

        renderTips(data.aiTacticalTips);

        el.results.classList.remove('hidden');
        el.results.scrollIntoView({ behavior: 'smooth', block: 'start' });
        // Anima a barra após o elemento estar visível
        requestAnimationFrame(() => {
            el.headshotBar.style.width = `${Math.min(hs, 100)}%`;
        });
    }

    function renderTips(rawTips) {
        el.tipsList.replaceChildren();

        const { notice, tips } = parseTips(rawTips);
        if (notice) {
            el.contingencyNotice.textContent = notice;
            el.contingencyNotice.classList.remove('hidden');
        } else {
            el.contingencyNotice.textContent = '';
            el.contingencyNotice.classList.add('hidden');
        }

        if (tips.length === 0) {
            tips.push('Nenhuma dica foi gerada para esta partida.');
        }

        tips.forEach((tip) => {
            const li = document.createElement('li');
            li.textContent = tip; // textContent evita injeção de HTML vindo da IA
            el.tipsList.appendChild(li);
        });
    }

    /**
     * Converte o texto puro da IA em um aviso opcional de contingência + lista de dicas,
     * removendo numeração ("1.", "2)"), marcadores ("-", "*", "•") e markdown simples.
     */
    function parseTips(raw) {
        if (!raw || typeof raw !== 'string') return { notice: null, tips: [] };
        let notice = null;
        const tips = [];

        raw.split(/\r?\n/).forEach((line) => {
            const trimmed = line.trim();
            if (!trimmed) return;
            if (/^\[Modo de Conting[êe]ncia/i.test(trimmed)) {
                notice = trimmed;
                return;
            }
            const clean = trimmed
                .replace(/^\s*(?:\d+\s*[.):-]|[-*•])\s*/, '')
                .replace(/\*\*(.+?)\*\*/g, '$1')
                .trim();
            if (clean) tips.push(clean);
        });

        return { notice, tips };
    }

    // ===================== Estados de UI =====================
    function setLoading(button, label, isLoading) {
        busy = isLoading;
        // Bloqueia os dois fluxos enquanto uma análise está em andamento
        el.button.disabled = isLoading;
        el.input.disabled = isLoading;
        el.imageButton.disabled = isLoading || !selectedFile;
        el.removeImageBtn.disabled = isLoading;

        button.classList.toggle('loading', isLoading);
        button.querySelector('.btn-label').textContent = isLoading ? 'Loading...' : label;
    }

    function showError(message) {
        el.errorMessage.textContent = message;
        el.errorBox.classList.remove('hidden');
    }

    function hideError() {
        el.errorBox.classList.add('hidden');
        el.errorMessage.textContent = '';
    }

    function formatBytes(bytes) {
        return bytes < 1024 * 1024
            ? `${(bytes / 1024).toFixed(0)} KB`
            : `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    }

    // ===================== Histórico recente =====================
    async function loadHistory() {
        try {
            const response = await fetch(API_BASE, { headers: { 'Accept': 'application/json' } });
            if (!response.ok) return;
            const items = await response.json();
            if (!Array.isArray(items) || items.length === 0) {
                el.historySection.classList.add('hidden');
                return;
            }
            renderHistory(items);
        } catch {
            // Falha silenciosa: o histórico é complementar
        }
    }

    function renderHistory(items) {
        el.historyList.replaceChildren();
        el.historyCount.textContent = `${items.length} ${items.length === 1 ? 'registro' : 'registros'}`;

        items.forEach((item) => {
            const li = document.createElement('li');
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'history-item';

            const left = document.createElement('div');
            left.className = 'history-left';

            const agent = document.createElement('span');
            agent.className = 'history-agent';
            agent.textContent = item.agentPlayed || '—';

            const nick = document.createElement('span');
            nick.className = 'history-nick';
            nick.textContent = item.playerNick || '—';

            left.append(agent, nick);

            const right = document.createElement('div');
            right.className = 'history-right';

            const kd = document.createElement('span');
            kd.className = 'history-kd';
            kd.textContent = `${item.kills ?? 0}/${item.deaths ?? 0}`;

            const hs = document.createElement('span');
            hs.textContent = `${(Number(item.headshotPercentage) || 0).toFixed(1)}% HS`;

            right.append(kd, hs);
            btn.append(left, right);
            btn.addEventListener('click', () => {
                hideError();
                renderResults(item, 'history');
            });

            li.appendChild(btn);
            el.historyList.appendChild(li);
        });

        el.historySection.classList.remove('hidden');
    }

    // Carrega o histórico salvo no PostgreSQL ao abrir a página
    loadHistory();

    /** Extrai uma mensagem legível do corpo de erro (ProblemDetail / erro padrão do Spring Boot). */
    async function extractErrorMessage(response) {
        const fallback = `Falha na análise (HTTP ${response.status}). Tente novamente.`;
        try {
            const body = await response.json();
            const detail = body.detail || body.message || body.error;
            return detail ? `Falha na análise (HTTP ${response.status}): ${detail}` : fallback;
        } catch {
            return fallback;
        }
    }
})();
