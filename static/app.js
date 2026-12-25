// NewsLens AI frontend. All verdicts come from the backend models.

const articleInput = document.getElementById("article");
const sampleSelect = document.getElementById("sample");
const checkButton = document.getElementById("check");
const statusText = document.getElementById("status");
const resultBox = document.getElementById("result");
const modelsLine = document.getElementById("models");

let samples = [];

// --- Small helpers -------------------------------------------------------

function escapeHtml(text) {
  return String(text)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function percent(value) {
  return Math.round(value * 100) + "%";
}

function setStatus(message, isError = false) {
  statusText.hidden = false;
  statusText.className = isError ? "status error" : "status";
  statusText.textContent = message;
}

// --- Samples ------------------------------------------------------------

async function loadSamples() {
  try {
    const response = await fetch("/api/samples");
    if (!response.ok) return;
    samples = await response.json();
    samples.forEach((sample, index) => {
      const option = document.createElement("option");
      option.value = String(index);
      option.textContent = sample.title;
      sampleSelect.appendChild(option);
    });
  } catch (error) {
    // Samples are a convenience only. The page still works with pasted text.
  }
}

sampleSelect.addEventListener("change", () => {
  const index = sampleSelect.value;
  if (index === "") return;
  articleInput.value = samples[Number(index)].text;
  resultBox.hidden = true;
  statusText.hidden = true;
});

// --- Analyze ------------------------------------------------------------

checkButton.addEventListener("click", async () => {
  const article = articleInput.value.trim();
  if (article.length < 60) {
    setStatus("Please paste a longer article.", true);
    return;
  }

  checkButton.disabled = true;
  resultBox.hidden = true;
  setStatus("Reading the article, making the summary and checking each claim. The first run can take a few minutes while the models load.");

  try {
    const response = await fetch("/api/analyze", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ article }),
    });
    const data = await response.json();
    if (!response.ok) {
      throw new Error(data.detail || "The analysis failed.");
    }
    render(data);
    setStatus("Done. Each claim below was checked by the NLI model.");
  } catch (error) {
    setStatus(error.message || "The analysis failed. Check the server window.", true);
  } finally {
    checkButton.disabled = false;
  }
});

// --- Render -------------------------------------------------------------

function render(data) {
  const trust = data.trust;
  const trustLabel = trust.score >= 80 ? "High trust" : trust.score >= 50 ? "Medium trust" : "Low trust";

  let html = "";

  // Trust score with its reasons, never the number alone.
  html += `
    <section class="card">
      <h2 class="section">Trust score</h2>
      <div class="trust">
        <div class="trust-score">${trust.score}<small>/100</small></div>
        <div class="trust-label">${trustLabel}</div>
      </div>
      <div class="bar"><span style="width:${trust.score}%"></span></div>
      <ul class="reasons">
        ${trust.reasons.map((reason) => `<li>${escapeHtml(reason)}</li>`).join("")}
      </ul>
      <div class="chips">
        <span class="chip">Article: ${escapeHtml(data.reading_time.article.label)} read</span>
        <span class="chip">Summary: ${escapeHtml(data.reading_time.summary.label)} read</span>
        <span class="chip">${data.sentences.length} article sentences</span>
      </div>
    </section>
  `;

  // Summary claims, one card each.
  html += `<h2 class="section" style="margin-left:4px">Summary · ${data.claims.length} claims</h2>`;

  data.claims.forEach((claim) => {
    const badge =
      claim.verdict === "supported"
        ? '<span class="badge supported">Supported</span>'
        : claim.verdict === "contradicted"
        ? '<span class="badge contradicted">Contradicted</span>'
        : '<span class="badge unsupported">Not supported</span>';

    html += `
      <article class="claim">
        <div class="claim-top">
          <span class="claim-id">${escapeHtml(claim.id)}</span>
          ${badge}
        </div>
        <p class="claim-text">${escapeHtml(claim.text)}</p>
    `;

    if (claim.evidence.length) {
      html += `<div class="sub">Source sentences</div>`;
      claim.evidence.forEach((item) => {
        html += `
          <div class="evidence">
            <p><strong>${escapeHtml(item.sentence_id)}.</strong> ${escapeHtml(item.text)}</p>
            <span class="meta">supports the claim · NLI confidence ${percent(item.nli_confidence)} · similarity ${percent(item.similarity)}</span>
          </div>
        `;
      });
    }

    if (claim.contradicted.length) {
      html += `<div class="sub">Contradicted by</div>`;
      claim.contradicted.forEach((item) => {
        html += `
          <div class="evidence contra">
            <p><strong>${escapeHtml(item.sentence_id)}.</strong> ${escapeHtml(item.text)}</p>
            <span class="meta">contradicts the claim · NLI confidence ${percent(item.nli_confidence)} · similarity ${percent(item.similarity)}</span>
          </div>
        `;
      });
    }

    if (claim.verdict === "unsupported") {
      html += `<p class="note">No article sentence supports this claim. The summary may contain a fact that is not in the article. Check it yourself.</p>`;
    }

    html += `</article>`;
  });

  // Missing important information.
  if (data.missing_info.length) {
    html += `
      <section class="card">
        <h2 class="section">Important information missing</h2>
        <p style="margin:0 0 12px;font-size:14px;color:var(--muted)">
          These article sentences hold facts (numbers, dates or names) that are far from the summary.
        </p>
    `;
    data.missing_info.forEach((item) => {
      html += `
        <div class="warn-item">
          <p><strong>${escapeHtml(item.sentence_id)}.</strong> ${escapeHtml(item.text)}</p>
          <div class="warn-facts">
            ${item.facts.map((fact) => `<span class="chip">${escapeHtml(fact)}</span>`).join("")}
          </div>
        </div>
      `;
    });
    html += `</section>`;
  }

  resultBox.innerHTML = html;
  resultBox.hidden = false;

  modelsLine.textContent = `Models: ${data.models.summarizer} · ${data.models.embedding} · ${data.models.nli}`;
}

loadSamples();
