/* NewsLens — stage 2: independent news fact verification.
   The summary stage calls NewsLensFacts.run() after a result is on screen.
   All verdicts and evidence come from the backend. */

(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  let factToken = 0;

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

  function formatDay(value) {
    if (!value) return "date not given";
    const date = new Date(value + "T00:00:00");
    if (Number.isNaN(date.getTime())) return value;
    return date.toLocaleDateString(undefined, {
      day: "numeric", month: "short", year: "numeric",
    });
  }

  function deviceId() {
    let id = localStorage.getItem("newslens.device");
    if (id && /^[A-Za-z0-9_-]{16,64}$/.test(id)) return id;
    const bytes = new Uint8Array(16);
    crypto.getRandomValues(bytes);
    id = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    localStorage.setItem("newslens.device", id);
    return id;
  }

  // ---------- Render: stage 2 (news fact check) ----------
  const STATUS_TEXT = {
    verified: "Verified / Corroborated",
    contradicted: "Contradicted",
    insufficient: "Insufficient Evidence",
    conflicting: "Conflicting Reports",
  };

  async function runFactCheck(text, historyId) {
    const token = ++factToken;
    const body = $("fact-body");
    if (!body) return;
    body.innerHTML = `
      <div class="panel loading-line">
        <span class="spinner" aria-hidden="true"></span>
        <p>Searching independent sources for the article's factual claims… This can take a moment.</p>
      </div>`;

    try {
      const response = await fetch("/api/factcheck", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          article: text,
          client_id: deviceId(),
          history_id: historyId || "",
          max_claims: 6,
        }),
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.detail || "The fact check failed.");
      if (token !== factToken) return;   // an older answer, ignore it
      renderFactCheck(data);
    } catch (error) {
      if (token !== factToken) return;
      body.innerHTML = `
        <div class="alert" role="alert">
          ${escapeHtml(error.message || "The fact check failed.")}
        </div>
        <button class="btn-quiet" type="button" id="fact-retry">Try the fact check again</button>`;
      const retry = $("fact-retry");
      if (retry) retry.addEventListener("click", () => runFactCheck(text, historyId));
    }
  }

  function statusChip(status) {
    return `<span class="status-badge ${escapeHtml(status)}">${escapeHtml(STATUS_TEXT[status] || status)}</span>`;
  }

  function renderFactCheck(fact) {
    const body = $("fact-body");
    if (!body) return;

    if (!fact.available) {
      body.innerHTML = `
        <div class="alert" role="alert">${escapeHtml(fact.message || "External search is not available now.")}</div>
        ${fact.search && fact.search.errors && fact.search.errors.length
          ? `<details class="tech"><summary>Search error details</summary><ul class="limits">${fact.search.errors
              .map((error) => `<li>${escapeHtml(error)}</li>`).join("")}</ul></details>`
          : ""}`;
      return;
    }

    const summary = fact.summary || { total: 0 };
    const counts = [
      ["verified", summary.verified || 0],
      ["contradicted", summary.contradicted || 0],
      ["conflicting", summary.conflicting || 0],
      ["insufficient", summary.insufficient || 0],
    ];

    let html = `
      <section class="result-card">
        <div class="result-head"><h3>Article fact summary</h3></div>
        <p class="trust-sub">${summary.total} factual claim(s) were taken from the article and checked against outside sources.</p>
        <div class="fact-counts">
          ${counts.map(([key, value]) => `
            <div class="fact-count ${key}">
              <strong>${value}</strong>
              <span>${escapeHtml(STATUS_TEXT[key])}</span>
            </div>`).join("")}
        </div>
        <p class="trust-sub">
          Sources used: ${(fact.search.providers || []).map((name) => escapeHtml(name)).join(", ")} ·
          ${fact.search.evidence_sources} evidence page(s) ·
          ${fact.search.queries} quer${fact.search.queries === 1 ? "y" : "ies"}
        </p>
        ${fact.corroboration
          ? `<p class="trust-sub">Corroboration: <strong>${fact.corroboration.percent}%</strong> of claims verified by independent sources. ${escapeHtml(fact.corroboration.method)}</p>`
          : `<p class="trust-sub">No claim had enough usable evidence for a corroboration figure. This is reported as it is; no score is invented.</p>`}
        ${fact.message ? `<p class="note">${escapeHtml(fact.message)}</p>` : ""}
        ${fact.search.errors && fact.search.errors.length
          ? `<p class="note">Some search services did not answer: ${fact.search.errors.map((e) => escapeHtml(e)).join("; ")}</p>`
          : ""}
      </section>
    `;

    if (!fact.claims.length) {
      html += `<p class="note">No clear factual claims were found in this article.</p>`;
      body.innerHTML = html;
      return;
    }

    fact.claims.forEach((claim) => {
      html += `
        <article class="fact-claim">
          <div class="claim-top">
            <span class="claim-id">${escapeHtml(claim.id)} · ${escapeHtml(claim.sentence_id)}</span>
            ${statusChip(claim.status)}
          </div>
          <p class="claim-text">${escapeHtml(claim.text)}</p>
          ${claim.check_text && claim.check_text !== claim.text
            ? `<p class="checked-as">Checked as: ${escapeHtml(claim.check_text)}</p>`
            : ""}
          <p class="fact-reason">${escapeHtml(claim.reason)}</p>
          <p class="fact-meta">
            ${claim.independent_source_count} independent source(s) ·
            ${claim.sources_checked} result(s) reviewed
            ${claim.entities && claim.entities.length ? " · names: " + claim.entities.map((e) => escapeHtml(e)).join(", ") : ""}
          </p>
      `;

      if (claim.evidence.length) {
        html += `<details class="evidence-box" ${claim.status === "verified" ? "" : "open"}>
          <summary>Show ${claim.evidence.length} evidence passage(s)</summary>`;
        claim.evidence.forEach((item) => {
          const relation =
            item.relation === "supports" ? "Supports" :
            item.relation === "contradicts" ? "Contradicts" : "Not decisive";
          html += `
            <div class="source-row ${escapeHtml(item.relation)}">
              <div class="source-head">
                <a href="${escapeHtml(item.url)}" target="_blank" rel="noopener noreferrer">${escapeHtml(item.title || item.publisher)}</a>
                <span class="rel-tag ${escapeHtml(item.relation)}">${relation}</span>
              </div>
              <p class="source-meta">
                ${escapeHtml(item.publisher)} · ${escapeHtml(formatDay(item.published_at))} ·
                credibility: ${escapeHtml(item.credibility.label)} ·
                model confidence ${percent(item.confidence)}
              </p>
              <p class="source-quote">“${escapeHtml(item.excerpt)}”</p>
              <p class="source-reason">${escapeHtml(item.credibility.reason)}</p>
            </div>`;
        });
        html += `</details>`;
      } else {
        html += `<p class="note">No usable evidence passage was found for this claim.</p>`;
      }

      if (claim.duplicates && claim.duplicates.length) {
        html += `
          <details class="evidence-box">
            <summary>${claim.duplicates.length} report(s) not counted as independent</summary>
            <p class="trust-sub">These results repeat a story that another source already published, so they do not add independent support.</p>
            <ul class="dup-list">
              ${claim.duplicates.map((dup) => `
                <li>
                  <a href="${escapeHtml(dup.url)}" target="_blank" rel="noopener noreferrer">${escapeHtml(dup.title || dup.publisher)}</a>
                  — ${escapeHtml(dup.publisher)} (${escapeHtml(dup.reason || "duplicate")})
                </li>`).join("")}
            </ul>
          </details>`;
      }

      if (claim.provider_errors && claim.provider_errors.length) {
        html += `<p class="note">Search note: ${claim.provider_errors.map((e) => escapeHtml(e)).join("; ")}</p>`;
      }

      html += `</article>`;
    });

    html += `<p class="trust-sub">${escapeHtml(fact.method || "")}</p>`;
    body.innerHTML = html;
  }

  window.NewsLensFacts = { run: runFactCheck, render: renderFactCheck };
})();
