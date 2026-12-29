# NewsLens AI — evaluation results

Made by `tools/evaluate.py`. Run it again to refresh this file.

- Samples: 4 news articles from `data/samples.json`.
- Claim pairs: 36 labelled pairs from `data/eval_set.json`.
- Summarizer: `sshleifer/distilbart-cnn-12-6`.
- Claim checker: `cross-encoder/nli-deberta-v3-small`, confidence limit 0.5.
- ROUGE scores come from the `rouge-score` package with stemming.

## 1. Summary quality

| Article | ROUGE-1 F1 | ROUGE-2 F1 | ROUGE-L F1 | SBERT similarity |
| --- | --- | --- | --- | --- |
| City launches free morning buses | 50.4 | 30.1 | 40.0 | 0.587 |
| Students build low-cost water filter | 58.9 | 39.4 | 41.9 | 0.614 |
| State plans new solar park in dry district | 47.3 | 34.1 | 42.7 | 0.895 |
| Museum reopens after two-year repair | 66.1 | 56.6 | 64.3 | 0.880 |
| **Mean** | **55.7** | **40.1** | **47.2** | **0.744** |

ROUGE-L F1 is the main number to quote. ROUGE-2 is always lower,
because BART writes its own words and rarely repeats a reference phrase.

## 2. Claim checking

Accuracy: **91.7%** of 36 pairs. 
Macro F1: **0.883**.

| Label | Pairs | Precision | Recall | F1 |
| --- | --- | --- | --- | --- |
| Supported | 17 | 100.0 | 100.0 | 100.0 |
| Contradicted | 13 | 91.7 | 84.6 | 88.0 |
| Neutral | 6 | 71.4 | 83.3 | 76.9 |

Neutral means the sentence does not decide the claim, or the model
is below the confidence limit. In the app it is shown as a source
sentence without a verdict, and the claim counts as not supported.

## 3. End-to-end on the samples

| Article | Trust Score | Claims | Supported | With evidence | Facts left out |
| --- | --- | --- | --- | --- | --- |
| City launches free morning buses | 100/100 | 3 | 3 | 3 | 5 |
| Students build low-cost water filter | 100/100 | 4 | 4 | 4 | 4 |
| State plans new solar park in dry district | 100/100 | 3 | 3 | 3 | 4 |
| Museum reopens after two-year repair | 100/100 | 4 | 4 | 4 | 3 |

Every evidence sentence is a real sentence of the article.
`tests/test_app.py` checks this rule on real model output.

