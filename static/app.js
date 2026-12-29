/* NewsLens frontend.
   All verdicts, evidence and scores come from the backend. This file only
   sends the article and draws the answer. */

(() => {
  "use strict";

  // ---------- Element handles ----------
  const $ = (id) => document.getElementById(id);
  const drop = $("drop");
  const fileInput = $("file");
  const fileInfo = $("fileinfo");
  const fileName = $("fname");
  const fileMeta = $("fmeta");
  const removeFile = $("removefile");
  const progress = $("progress");
  const progressText = $("progress-text");
  const uploadError = $("upload-error");
  const article = $("article");
  const count = $("count");
  const sampleSelect = $("sample");
  const clearBtn = $("clear");
  const runBtn = $("run");
  const statusText = $("status");
  const emptyState = $("empty");
  const resultBox = $("result");
  const historyList = $("history-list");
  const historyEmpty = $("history-empty");
  const historyCount = $("history-count");
  const historyClear = $("history-clear");
  const modelsLine = $("models");

  const state = {
    samples: [],
    document: null,   // {filename, kind, words, pages}
    loading: false,
  };

  // ---------- Device id (anonymous, one per browser) ----------
  function deviceId() {
    let id = localStorage.getItem("newslens.device");
    if (id && /^[A-Za-z0-9_-]{16,64}$/.test(id)) return id;
    const bytes = new Uint8Array(16);
    crypto.getRandomValues(bytes);
    id = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    localStorage.setItem("newslens.device", id);
    return id;
  }

  // ---------- Helpers ----------
  function escapeHtml(text) {
    return String(text)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function percent(value) {
    return Math.round((Number(value) || 0) * 100) + "%";
  }

  function wordCount(text) {
    const trimmed = text.trim();
    return trimmed ? trimmed.split(/\s+/).length : 0;
  }

  function formatDate(seconds) {
    const date = new Date(seconds * 1000);
    return date.toLocaleString(undefined, {
      day: "numeric", month: "short", year: "numeric",
      hour: "2-digit", minute: "2-digit",
    });
  }

  function setStatus(message, isError = false) {
    statusText.hidden = !message;
    statusText.className = isError ? "status error" : "status";
    statusText.textContent = message || "";
  }

  function showUploadError(message) {
    uploadError.hidden = !message;
    uploadError.textContent = message || "";
  }

  function busy(isBusy, message) {
    state.loading = isBusy;
    runBtn.disabled = isBusy;
    progress.hidden = !isBusy;
    if (message) progressText.textContent = message;
  }

  // ---------- Views ----------
  const views = ["analyze", "history", "method"];
  function showView(name) {
    views.forEach((view) => {
      $("view-" + view).hidden = view !== name;
    });
    document.querySelectorAll(".tab").forEach((tab) => {
      tab.classList.toggle("is-on", tab.dataset.view === name);
    });
    if (name === "history") loadHistory();
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  document.querySelectorAll(".tab").forEach((tab) => {
    tab.addEventListener("click", () => showView(tab.dataset.view));
  });

  // ---------- Text input ----------
  function updateCount() {
    const words = wordCount(article.value);
    count.textContent = words + (words === 1 ? " word" : " words");
  }

  article.addEventListener("input", () => {
    updateCount();
    if (article.value.trim()) showUploadError("");
  });

  clearBtn.addEventListener("click", () => {
    article.value = "";
    sampleSelect.value = "";
    updateCount();
    setStatus("");
    showUploadError("");
    removeDocument();
  });

  async function loadSamples() {
    try {
      const response = await fetch("/api/samples");
      if (!response.ok) return;
      state.samples = await response.json();
      state.samples.forEach((sample, index) => {
        const option = document.createElement("option");
        option.value = String(index);
        option.textContent = sample.title;
        sampleSelect.appendChild(option);
      });
    } catch (error) {
      /* Samples are a convenience. The page works without them. */
    }
  }

  sampleSelect.addEventListener("change", () => {
    if (sampleSelect.value === "") return;
    const sample = state.samples[Number(sampleSelect.value)];
    if (!sample) return;
    removeDocument();
    article.value = sample.text;
    article.dataset.source = sample.title;
    updateCount();
    setStatus("");
    resultBox.hidden = true;
    emptyState.hidden = false;
  });

  // ---------- Document upload ----------
  function chooseFile() {
    fileInput.click();
  }

  drop.addEventListener("click", chooseFile);
  drop.addEventListener("keydown", (event) => {
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      chooseFile();
    }
  });

  ["dragenter", "dragover"].forEach((name) => {
    drop.addEventListener(name, (event) => {
      event.preventDefault();
      drop.classList.add("over");
    });
  });
  ["dragleave", "drop"].forEach((name) => {
    drop.addEventListener(name, (event) => {
      event.preventDefault();
      drop.classList.remove("over");
    });
  });
  drop.addEventListener("drop", (event) => {
    const file = event.dataTransfer.files && event.dataTransfer.files[0];
    if (file) handleFile(file);
  });

  fileInput.addEventListener("change", () => {
    if (fileInput.files && fileInput.files[0]) handleFile(fileInput.files[0]);
  });

  function removeDocument() {
    state.document = null;
    fileInfo.hidden = true;
    fileInput.value = "";
    drop.hidden = false;
    showUploadError("");
  }
  removeFile.addEventListener("click", removeDocument);

  async function handleFile(file) {
    showUploadError("");
    setStatus("");
    if (file.size > 10 * 1024 * 1024) {
      showUploadError("This file is larger than 10 MB. Choose a smaller file.");
      return;
    }
    drop.hidden = true;
    fileInfo.hidden = false;
    fileName.textContent = file.name;
    fileMeta.textContent =
      (file.size / 1024).toFixed(0) + " KB · reading text…";

    const body = new FormData();
    body.append("file", file);

    busy(true, "Reading the document…");
    progressText.textContent = "Reading the document…";

    try {
      const response = await fetch("/api/extract", { method: "POST", body });
      const data = await response.json();
      if (!response.ok) throw new Error(data.detail || "The file could not be read.");

      state.document = data;
      article.value = data.text;
      article.dataset.source = data.filename;
      updateCount();
      resultBox.hidden = true;
      emptyState.hidden = false;
      setStatus("Text extracted. Review it above, then select Summarize and check.");
      fileName.textContent = data.filename;
      fileMeta.textContent =
        data.kind.toUpperCase() +
        (data.pages ? " · " + data.pages + " pages" : "") +
        " · " + wordCount(data.text) + " words";
    } catch (error) {
      showUploadError(error.message || "The file could not be read.");
      fileName.textContent = file.name;
      fileMeta.textContent = "Not read.";
    } finally {
      busy(false);
    }
  }

  // ---------- Run analysis ----------
  runBtn.addEventListener("click", async () => {
    const text = article.value.trim();
    if (text.length < 120) {
      setStatus("Add more text. You need at least 120 characters.", true);
      article.focus();
      return;
    }

    setStatus("");
    busy(true, "Writing the summary, then checking each claim. The first run loads the models and is slow.");
    resultBox.hidden = true;
    emptyState.hidden = true;

    try {
      const response = await fetch("/api/analyze", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          article: text,
          source_name: article.dataset.source || (state.document && state.document.filename) || "Pasted text",
          client_id: deviceId(),
          save: true,
        }),
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.detail || "The analysis failed.");
      renderResult(data, null);
      setStatus(data.history_error || "");
    } catch (error) {
      setStatus(error.message || "The analysis failed. Please try again.", true);
      emptyState.hidden = false;
    } finally {
      busy(false);
      updateCount();
    }
  });

  // ---------- Render ----------
  function gauge(score) {
    const radius = 40;
    const circumference = 2 * Math.PI * radius;
    const filled = Math.max(0, Math.min(100, score)) / 100 * circumference;
    const color = score >= 80 ? "#1f6448" : score >= 50 ? "#b87517" : "#a3342a";
    return `
      <div class="gauge">
        <svg width="96" height="96" viewBox="0 0 96 96">
          <circle cx="48" cy="48" r="${radius}" fill="none" stroke="#ebe5d8" stroke-width="7"/>
          <circle cx="48" cy="48" r="${radius}" fill="none" stroke="${color}" stroke-width="7"
                  stroke-linecap="round" stroke-dasharray="${filled.toFixed(1)} ${circumference.toFixed(1)}"/>
        </svg>
        <div class="gauge-num"><strong>${score}</strong><span>/ 100</span></div>
      </div>`;
  }

  function renderResult(data, recordId) {
    const trust = data.trust || { score: 0, reasons: [] };
    const label = trust.score >= 80 ? "High trust" : trust.score >= 50 ? "Medium trust" : "Low trust";
    const source = data.source_name || "Pasted text";
    const time = data.generated_at ? formatDate(data.generated_at) : "";

    let html = `
      <section class="result-card">
        <div class="result-head">
          <h2>Summary</h2>
          <div class="result-actions">
            <button class="btn-quiet" type="button" data-action="copy">Copy</button>
            <button class="btn-quiet" type="button" data-action="download">Download</button>
          </div>
        </div>
        <p class="summary-text">${escapeHtml(data.summary)}</p>
        <div class="summary-meta">
          <span class="chip">${escapeHtml(source)}</span>
          ${time ? `<span class="chip">${escapeHtml(time)}</span>` : ""}
          <span class="chip">Summary: ${escapeHtml(data.reading_time.summary.label)} read</span>
          <span class="chip">Article: ${escapeHtml(data.reading_time.article.label)} read</span>
          <span class="chip">${data.sentences.length} source sentences</span>
        </div>
      </section>

      <section class="result-card">
        <div class="result-head"><h2>Trust score</h2></div>
        <div class="trust-row">
          ${gauge(trust.score)}
          <div class="trust-side">
            <p class="trust-label">${label}</p>
            <p class="trust-sub">Consistency with the supplied article. This is not a check that the news is true.</p>
          </div>
        </div>
        <ul class="reasons">
          ${(trust.reasons || []).map((reason) => `<li>${escapeHtml(reason)}</li>`).join("")}
        </ul>
      </section>

      <h2 class="section-title">Summary statements · ${data.claims.length} checked</h2>
    `;

    data.claims.forEach((claim) => {
      const kind =
        claim.verdict === "supported" ? ["supported", "Supported"] :
        claim.verdict === "contradicted" ? ["contradicted", "Contradicted"] :
        ["unsupported", "Not supported"];

      html += `
        <article class="claim">
          <div class="claim-top">
            <span class="claim-id">${escapeHtml(claim.id)}</span>
            <span class="badge ${kind[0]}">${kind[1]}</span>
          </div>
          <p class="claim-text">${escapeHtml(claim.text)}</p>
      `;

      if (claim.evidence.length) {
        html += `<div class="sub">Source evidence</div>`;
        claim.evidence.forEach((item) => {
          html += `
            <div class="evidence">
              <p><span class="src">${escapeHtml(item.sentence_id)}</span>${escapeHtml(item.text)}</p>
              <span class="meta">supports the claim · model confidence ${percent(item.nli_confidence)} · similarity ${percent(item.similarity)}</span>
            </div>`;
        });
      }

      if (claim.contradicted.length) {
        html += `<div class="sub">Contradicted by</div>`;
        claim.contradicted.forEach((item) => {
          html += `
            <div class="evidence contra">
              <p><span class="src">${escapeHtml(item.sentence_id)}</span>${escapeHtml(item.text)}</p>
              <span class="meta">contradicts the claim · model confidence ${percent(item.nli_confidence)} · similarity ${percent(item.similarity)}</span>
            </div>`;
        });
      }

      if (claim.verdict === "unsupported") {
        html += `<p class="note">No source sentence supports this statement. Read the article before you trust it.</p>`;
      }

      html += `</article>`;
    });

    if (data.missing_info && data.missing_info.length) {
      html += `
        <section class="result-card">
          <div class="result-head"><h2>Facts left out</h2></div>
          <p class="trust-sub" style="margin-bottom:12px">These source sentences hold numbers, dates or names that are not close to any summary statement.</p>
      `;
      data.missing_info.forEach((item) => {
        html += `
          <div class="miss-item">
            <p><span class="src">${escapeHtml(item.sentence_id)}</span> ${escapeHtml(item.text)}</p>
            <div class="facts">
              ${item.facts.map((fact) => `<span class="chip">${escapeHtml(fact)}</span>`).join("")}
            </div>
          </div>`;
      });
      html += `</section>`;
    }

    if (!recordId && data.id) {
      html += `<p class="privacy">Saved to <button class="btn-quiet" type="button" data-action="history" style="padding:0;font-size:12px;color:#1c5a4d;text-decoration:underline">History</button>.</p>`;
    }

    resultBox.innerHTML = html;
    resultBox.hidden = false;
    emptyState.hidden = true;

    const summary = data.summary;
    resultBox.querySelector('[data-action="copy"]').addEventListener("click", async (event) => {
      try {
        await navigator.clipboard.writeText(summary);
        event.target.textContent = "Copied";
        setTimeout(() => { event.target.textContent = "Copy"; }, 1600);
      } catch (error) {
        setStatus("Copy failed. Select the text and copy it yourself.", true);
      }
    });

    resultBox.querySelector('[data-action="download"]').addEventListener("click", () => {
      const lines = [
        "NewsLens AI — summary with source evidence",
        "",
        "Summary: " + summary,
        "Trust score: " + trust.score + "/100 (consistency with the supplied article)",
        "",
        trust.reasons.map((reason) => "- " + reason).join("\n"),
        "",
        "Claims:",
        ...data.claims.map((claim) =>
          claim.id + " [" + claim.verdict + "] " + claim.text + "\n" +
          (claim.evidence.length
            ? "  evidence: " + claim.evidence.map((e) => e.sentence_id).join(", ")
            : "  evidence: none")
        ),
      ];
      const blob = new Blob([lines.join("\n")], { type: "text/plain;charset=utf-8" });
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = "newslens-summary.txt";
      link.click();
      URL.revokeObjectURL(url);
    });

    const historyLink = resultBox.querySelector('[data-action="history"]');
    if (historyLink) historyLink.addEventListener("click", () => showView("history"));

    resultBox.scrollIntoView({ block: "start", behavior: "smooth" });
  }

  // ---------- History ----------
  async function loadHistory() {
    historyList.innerHTML = `<p class="count">Loading…</p>`;
    historyEmpty.hidden = true;
    try {
      const response = await fetch("/api/history?client_id=" + encodeURIComponent(deviceId()) + "&limit=100");
      if (!response.ok) throw new Error("Could not load history.");
      const items = await response.json();
      historyCount.textContent = items.length + (items.length === 1 ? " saved summary" : " saved summaries");
      historyClear.hidden = items.length === 0;
      historyList.innerHTML = "";

      if (!items.length) {
        historyEmpty.hidden = false;
        return;
      }

      items.forEach((item) => {
        const level = item.trust_score >= 80 ? "" : item.trust_score >= 50 ? "mid" : "low";
        const row = document.createElement("div");
        row.className = "hist-item";
        row.innerHTML = `
          <button class="hist-main" type="button">
            <p class="hist-title">${escapeHtml(item.title || "Untitled analysis")}</p>
            <p class="hist-sub">${escapeHtml(item.source_name || "Pasted text")} · ${escapeHtml(formatDate(item.created_at))} · ${item.claim_count} claims</p>
          </button>
          <div class="hist-side">
            <span class="score-pill ${level}">${item.trust_score}/100</span>
            <button class="btn-quiet danger" type="button" title="Delete this summary" aria-label="Delete this summary">Delete</button>
          </div>
        `;
        row.querySelector(".hist-main").addEventListener("click", () => openHistoryItem(item.id));
        row.querySelector(".btn-quiet").addEventListener("click", () => deleteHistoryItem(item.id));
        historyList.appendChild(row);
      });
    } catch (error) {
      historyList.innerHTML = `<p class="alert">${escapeHtml(error.message)}</p>`;
    }
  }

  async function openHistoryItem(id) {
    try {
      const response = await fetch(
        "/api/history/" + encodeURIComponent(id) + "?client_id=" + encodeURIComponent(deviceId())
      );
      const data = await response.json();
      if (!response.ok) throw new Error(data.detail || "Could not open this summary.");
      showView("analyze");
      article.value = "";
      article.dataset.source = data.source_name || "";
      updateCount();
      emptyState.hidden = true;
      renderResult(data, id);
      setStatus("Opened a saved summary.");
    } catch (error) {
      setStatus(error.message, true);
    }
  }

  async function deleteHistoryItem(id) {
    if (!confirm("Delete this saved summary?")) return;
    try {
      const response = await fetch(
        "/api/history/" + encodeURIComponent(id) + "?client_id=" + encodeURIComponent(deviceId()),
        { method: "DELETE" }
      );
      if (!response.ok) throw new Error("Could not delete this summary.");
      loadHistory();
    } catch (error) {
      setStatus(error.message, true);
    }
  }

  historyClear.addEventListener("click", async () => {
    if (!confirm("Delete all saved summaries from this device?")) return;
    try {
      const response = await fetch(
        "/api/history?client_id=" + encodeURIComponent(deviceId()),
        { method: "DELETE" }
      );
      if (!response.ok) throw new Error("Could not clear history.");
      loadHistory();
    } catch (error) {
      historyCount.textContent = error.message;
    }
  });

  // ---------- Start ----------
  loadSamples();
  updateCount();
  fetch("/api/health")
    .then((response) => response.json())
    .then((data) => {
      modelsLine.textContent =
        "Models: " + data.models.summarizer + " · " + data.models.embedding + " · " + data.models.nli;
    })
    .catch(() => {});
})();
