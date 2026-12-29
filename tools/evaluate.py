"""Measure NewsLens AI on the four sample articles.

Run from the project folder:

    python tools/evaluate.py

The script reports three things, each with a known standard:

1. Summary quality: ROUGE-1, ROUGE-2 and ROUGE-L F1 between the summary that
   BART writes and a human reference summary in data/eval_set.json.
   ROUGE is the usual metric for news summarization. The score comes from the
   Google `rouge-score` package, not from our own code.

2. Claim checking: accuracy, precision, recall and F1 of the NLI model on 36
   labelled (article sentence, claim) pairs. The labels are supported,
   contradicted and neutral; the prediction uses the same code and the same
   confidence limit as the app.

3. End-to-end: the Trust Score and the evidence coverage that the real
   pipeline gives on each sample.

The script writes docs/evaluation.md and prints the same tables.
These numbers are small: four articles and 36 pairs. They show that the
system works and where it fails. They are not a benchmark.
"""

import json
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np

ROOT = Path(__file__).parent.parent
sys.path.insert(0, str(ROOT))

import config  # noqa: E402
import models  # noqa: E402
import pipeline  # noqa: E402
import reasoning  # noqa: E402

EVAL_PATH = ROOT / "data" / "eval_set.json"
OUT_PATH = ROOT / "docs" / "evaluation.md"
LABELS = ["supported", "contradicted", "neutral"]
DISPLAY = {"supported": "Supported", "contradicted": "Contradicted", "neutral": "Neutral"}


def load_eval() -> list[dict]:
    with open(EVAL_PATH, encoding="utf-8") as file:
        return json.load(file)


# ---------------------------------------------------------------- summaries

def rouge_scores(hypothesis: str, reference: str) -> dict:
    """ROUGE-1 / ROUGE-2 / ROUGE-L F1 with the standard scorer."""
    from rouge_score import rouge_scorer

    scorer = rouge_scorer.RougeScorer(["rouge1", "rouge2", "rougeL"], use_stemmer=True)
    scores = scorer.score(reference, hypothesis)
    return {
        "rouge1": scores["rouge1"].fmeasure,
        "rouge2": scores["rouge2"].fmeasure,
        "rougeL": scores["rougeL"].fmeasure,
    }


def semantic_similarity(text_a: str, text_b: str) -> float:
    """Cosine similarity of the two texts with the SBERT model used in the app."""
    vectors = models.embed_texts([text_a, text_b])
    return float(np.dot(vectors[0], vectors[1]))


# ------------------------------------------------------------- claim checks

def predict_label(premise: str, claim: str) -> tuple[str, float]:
    """Predict a label for one pair, with the rule that the app uses."""
    scores = models.nli_scores([(premise, claim)])[0]
    label = max(scores, key=scores.get)
    confidence = scores[label]
    if confidence < config.NLI_MIN_CONFIDENCE:
        return "neutral", confidence
    return label, confidence


def classification_report(gold: list[str], pred: list[str]) -> dict:
    """Accuracy, macro F1 and per-class precision / recall / F1."""
    total = len(gold)
    correct = sum(1 for g, p in zip(gold, pred) if g == p)
    per_class = {}
    for label in LABELS:
        tp = sum(1 for g, p in zip(gold, pred) if g == label and p == label)
        fp = sum(1 for g, p in zip(gold, pred) if g != label and p == label)
        fn = sum(1 for g, p in zip(gold, pred) if g == label and p != label)
        precision = tp / (tp + fp) if tp + fp else 0.0
        recall = tp / (tp + fn) if tp + fn else 0.0
        f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
        per_class[label] = {
            "support": sum(1 for g in gold if g == label),
            "precision": precision,
            "recall": recall,
            "f1": f1,
        }
    macro_f1 = sum(row["f1"] for row in per_class.values()) / len(LABELS)
    return {
        "accuracy": correct / total if total else 0.0,
        "macro_f1": macro_f1,
        "per_class": per_class,
    }


# ------------------------------------------------------------------- report

def mean(values: list[float]) -> float:
    return sum(values) / len(values) if values else 0.0


def pct(value: float) -> str:
    return f"{value * 100:.1f}"


def main() -> None:
    samples = pipeline.load_samples()
    eval_set = load_eval()

    summary_rows = []
    end_to_end_rows = []
    gold, pred = [], []

    for sample, gold_item in zip(samples, eval_set):
        result = pipeline.analyze(sample["text"], source_name=sample["title"])
        summary = result["summary"]
        scores = rouge_scores(summary, gold_item["reference_summary"])
        similarity = semantic_similarity(summary, gold_item["reference_summary"])

        claims = result["claims"]
        supported = sum(1 for c in claims if c["verdict"] == "supported")
        with_evidence = sum(1 for c in claims if c["evidence"])

        summary_rows.append(
            {
                "title": sample["title"],
                "rouge1": scores["rouge1"],
                "rouge2": scores["rouge2"],
                "rougeL": scores["rougeL"],
                "semantic": similarity,
            }
        )
        end_to_end_rows.append(
            {
                "title": sample["title"],
                "trust": result["trust"]["score"],
                "claims": len(claims),
                "supported": supported,
                "with_evidence": with_evidence,
                "missing": len(result["missing_info"]),
            }
        )

        print(f"\n=== {sample['title']}")
        print(f"BART summary: {summary}")
        print(f"Reference:    {gold_item['reference_summary']}")

        for pair in gold_item["pairs"]:
            label, confidence = predict_label(pair["premise"], pair["claim"])
            gold.append(pair["label"])
            pred.append(label)
            mark = "ok  " if label == pair["label"] else "MISS"
            print(
                f"  {mark} gold={DISPLAY[pair['label']]:<13} "
                f"pred={DISPLAY[label]:<13} conf={confidence:.2f}  {pair['claim']}"
            )

    report = classification_report(gold, pred)

    lines = []
    lines.append("# NewsLens AI — evaluation results\n")
    lines.append("Made by `tools/evaluate.py`. Run it again to refresh this file.\n")
    lines.append(f"- Samples: {len(samples)} news articles from `data/samples.json`.")
    lines.append(f"- Claim pairs: {len(gold)} labelled pairs from `data/eval_set.json`.")
    lines.append(f"- Summarizer: `{config.SUMMARIZER_MODEL}`.")
    lines.append(f"- Claim checker: `{config.NLI_MODEL}`, confidence limit {config.NLI_MIN_CONFIDENCE}.")
    lines.append("- ROUGE scores come from the `rouge-score` package with stemming.\n")

    lines.append("## 1. Summary quality\n")
    lines.append("| Article | ROUGE-1 F1 | ROUGE-2 F1 | ROUGE-L F1 | SBERT similarity |")
    lines.append("| --- | --- | --- | --- | --- |")
    for row in summary_rows:
        lines.append(
            f"| {row['title']} | {pct(row['rouge1'])} | {pct(row['rouge2'])} "
            f"| {pct(row['rougeL'])} | {row['semantic']:.3f} |"
        )
    lines.append(
        f"| **Mean** | **{pct(mean([r['rouge1'] for r in summary_rows]))}** "
        f"| **{pct(mean([r['rouge2'] for r in summary_rows]))}** "
        f"| **{pct(mean([r['rougeL'] for r in summary_rows]))}** "
        f"| **{mean([r['semantic'] for r in summary_rows]):.3f}** |\n"
    )
    lines.append("ROUGE-L F1 is the main number to quote. ROUGE-2 is always lower,")
    lines.append("because BART writes its own words and rarely repeats a reference phrase.\n")

    lines.append("## 2. Claim checking\n")
    lines.append(f"Accuracy: **{pct(report['accuracy'])}%** of {len(gold)} pairs. ")
    lines.append(f"Macro F1: **{report['macro_f1']:.3f}**.\n")
    lines.append("| Label | Pairs | Precision | Recall | F1 |")
    lines.append("| --- | --- | --- | --- | --- |")
    for label in LABELS:
        row = report["per_class"][label]
        lines.append(
            f"| {DISPLAY[label]} | {row['support']} | {pct(row['precision'])} "
            f"| {pct(row['recall'])} | {pct(row['f1'])} |"
        )
    lines.append("")
    lines.append("Neutral means the sentence does not decide the claim, or the model")
    lines.append("is below the confidence limit. In the app it is shown as a source")
    lines.append("sentence without a verdict, and the claim counts as not supported.\n")

    lines.append("## 3. End-to-end on the samples\n")
    lines.append("| Article | Trust Score | Claims | Supported | With evidence | Facts left out |")
    lines.append("| --- | --- | --- | --- | --- | --- |")
    for row in end_to_end_rows:
        lines.append(
            f"| {row['title']} | {row['trust']}/100 | {row['claims']} "
            f"| {row['supported']} | {row['with_evidence']} | {row['missing']} |"
        )
    lines.append("")
    lines.append("Every evidence sentence is a real sentence of the article.")
    lines.append("`tests/test_app.py` checks this rule on real model output.\n")

    OUT_PATH.parent.mkdir(exist_ok=True)
    OUT_PATH.write_text("\n".join(lines) + "\n", encoding="utf-8")

    print("\n--- summary quality")
    for row in summary_rows:
        print(
            f"{row['title'][:45]:<47} R1 {pct(row['rouge1']):>5}  "
            f"R2 {pct(row['rouge2']):>5}  RL {pct(row['rougeL']):>5}  "
            f"SBERT {row['semantic']:.3f}"
        )
    print("\n--- claim checking")
    print(f"accuracy {pct(report['accuracy'])}%   macro F1 {report['macro_f1']:.3f}")
    for label in LABELS:
        row = report["per_class"][label]
        print(
            f"{DISPLAY[label]:<13} n={row['support']:<3} "
            f"P {pct(row['precision']):>5}  R {pct(row['recall']):>5}  F1 {pct(row['f1']):>5}"
        )
    print("\n--- end to end")
    for row in end_to_end_rows:
        print(
            f"{row['title'][:45]:<47} trust {row['trust']:>3}  "
            f"supported {row['supported']}/{row['claims']}  "
            f"evidence {row['with_evidence']}/{row['claims']}  missing {row['missing']}"
        )
    print(f"\nwrote {OUT_PATH.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
