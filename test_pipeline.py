"""Run the NewsLens AI pipeline on all sample articles and print a results table.

Use this output for the report. Verdicts and scores come from the real models.

Run from the project folder:   python test_pipeline.py
"""

import pipeline

def main():
    samples = pipeline.load_samples()
    print(f"NewsLens AI pipeline test on {len(samples)} sample articles\n")

    for item in samples:
        result = pipeline.analyze(item["text"])
        trust = result["trust"]
        print("=" * 72)
        print(f"ARTICLE : {item['title']}")
        print(f"SUMMARY : {result['summary']}")
        print(f"TRUST   : {trust['score']}/100")
        for reason in trust["reasons"]:
            print(f"          - {reason}")
        print(f"READING : article {result['reading_time']['article']['label']}"
              f" | summary {result['reading_time']['summary']['label']}")
        print("CLAIMS  :")
        for claim in result["claims"]:
            evidence = ", ".join(
                f"{e['sentence_id']} (p={e['nli_confidence']:.2f})"
                for e in claim["evidence"]
            ) or "none"
            contradicted = ", ".join(
                f"{c['sentence_id']} (p={c['nli_confidence']:.2f})"
                for c in claim["contradicted"]
            ) or "none"
            print(f"  {claim['id']} [{claim['verdict']}] {claim['text']}")
            print(f"      evidence   : {evidence}")
            print(f"      contradicted: {contradicted}")
        if result["missing_info"]:
            print("MISSING :")
            for miss in result["missing_info"]:
                print(f"  {miss['sentence_id']} (sim={miss['similarity']}): {miss['text']}")
        else:
            print("MISSING : none")
        print()

    print("Done.")


if __name__ == "__main__":
    main()
