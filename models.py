"""Lazy model loading and the three model calls used by NewsLens AI.

Each model is loaded the first time it is needed and then kept in memory.
The first request is slow (it downloads the weights once). Later requests
reuse the same cached objects.
"""

import pickle
import re
from functools import lru_cache

import torch
from huggingface_hub import hf_hub_download
from sentence_transformers import CrossEncoder, SentenceTransformer
from transformers import AutoConfig, AutoModelForSeq2SeqLM, AutoTokenizer

import config


def _load_old_style_bin(model_name: str):
    """Load a model whose weights are in the old pytorch_model.bin format.

    distilbart-cnn-12-6 (and some other public models) store weights in an
    old PyTorch format. New PyTorch versions block that format by default.
    Here we read that one known file ourselves, then fill the model.
    """
    model_config = AutoConfig.from_pretrained(model_name)
    # Build an empty model first. "meta" means no real memory is used yet,
    # so the laptop never holds two full copies of the weights.
    with torch.device("meta"):
        model = AutoModelForSeq2SeqLM.from_config(model_config)
    weights_file = hf_hub_download(model_name, "pytorch_model.bin")
    state = torch.load(weights_file, map_location="cpu", weights_only=False)
    # assign=True puts the loaded tensors into the model directly.
    # strict=False skips the tied output layer, which we tie below.
    model.load_state_dict(state, strict=False, assign=True)
    model.tie_weights()
    del state
    return model


@lru_cache(maxsize=1)
def get_summarizer():
    """Load the BART tokenizer and model once and cache them."""
    tokenizer = AutoTokenizer.from_pretrained(config.SUMMARIZER_MODEL)
    try:
        # Normal path. Newer model folders use safe tensor files.
        model = AutoModelForSeq2SeqLM.from_pretrained(config.SUMMARIZER_MODEL)
    except pickle.UnpicklingError:
        model = _load_old_style_bin(config.SUMMARIZER_MODEL)
    model.eval()  # inference mode, no training
    return tokenizer, model


@lru_cache(maxsize=1)
def get_embedder():
    """Load the sentence embedding model once and cache it."""
    return SentenceTransformer(config.EMBEDDING_MODEL, device="cpu")


@lru_cache(maxsize=1)
def get_nli_model():
    """Load the cross-encoder NLI model once and cache it."""
    return CrossEncoder(config.NLI_MODEL, device="cpu")


def summarize(text: str, max_tokens: int | None = None) -> str:
    """Make one short summary of the article with the BART model."""
    tokenizer, model = get_summarizer()

    # BART reads at most 1024 tokens. The caller must split longer text first.
    inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=1024)
    with torch.no_grad():  # we only infer, so no gradients are needed
        output = model.generate(
            **inputs,
            max_length=max_tokens or config.SUMMARY_MAX_TOKENS,
            min_length=min(config.SUMMARY_MIN_TOKENS, (max_tokens or config.SUMMARY_MAX_TOKENS) - 10),
            num_beams=4,          # beam search gives a more stable summary
            do_sample=False,      # deterministic output, no random sampling
        )
    summary = tokenizer.decode(output[0], skip_special_tokens=True).strip()
    # BART puts a space before the full stop ("Tuesday ."). Remove it: the page
    # reads better, and the NLI model scores clean sentences more reliably.
    summary = re.sub(r"\s+([.,;:!?])", r"\1", summary)
    return summary


def embed_texts(texts: list[str]):
    """Turn texts into normalized vectors. Dot product of two = cosine similarity."""
    return get_embedder().encode(
        texts,
        normalize_embeddings=True,
        convert_to_numpy=True,
    )


def _nli_label_names(model) -> list[str]:
    """Read the label order from the model config, lowercased."""
    id2label = model.config.id2label
    return [str(id2label[i]).lower() for i in range(len(id2label))]


def nli_scores(pairs: list[tuple[str, str]]) -> list[dict]:
    """Score (article sentence, claim) pairs and return named label scores.

    The model returns one row of 3 numbers per pair. The label order comes
    from the model itself, so we never hardcode "0 is contradiction".
    """
    model = get_nli_model()
    labels = _nli_label_names(model)
    rows = model.predict(pairs, apply_softmax=True)

    results = []
    for row in rows:
        scores = {name: float(value) for name, value in zip(labels, row)}
        # Normalise names to our three words.
        results.append(
            {
                "supported": scores.get("entailment", 0.0),
                "contradicted": scores.get("contradiction", 0.0),
                "neutral": scores.get("neutral", 0.0),
            }
        )
    return results
