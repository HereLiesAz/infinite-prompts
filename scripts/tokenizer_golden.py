#!/usr/bin/env python3
"""Regenerate tests/fixtures/tokenizer-golden.json and tokenizer-decode-golden.json from Hugging Face `tokenizers`.

The Kotlin port (shared/ Lfm3Tokenizer) must reproduce these ids and texts exactly. Needs `pip install tokenizers`.
Run from the repository root: python3 scripts/tokenizer_golden.py
"""
import json
import pathlib

from tokenizers import Tokenizer

ROOT = pathlib.Path(__file__).resolve().parent.parent
TEXTS = [
    "Hello, world!",
    "The day it became reasonable to stop trying.",
    "  leading and trailing  ",
    "Ünïcödé — naïve café 日本語 😀 emoji",
    "line1\nline2\n\nline4\r\nend",
    "<|startoftext|><|im_start|>system\nbe brief<|im_end|>\n<|im_start|>user\nhi<|im_end|>\n<|im_start|>assistant\n<think></think>",
    "numbers 1234567 and 3.14159, don't won't I'll",
    "<think>x</think> <tools> tab\there",
    "",
    "a",
    "   ",
    "'s 'T 'RE",
    "x" * 50,
    "a\u3000\u3000b",
    "x\u2003y\u2003\u2003z\u00a0\u00a0w\u0085v",
    "tail\u2003",
    "\u3000lead",
    '{"precedents":["An ancient surrealist sculpture."],"task":"Invent a new premise."}',
]

MESSAGES = [
    [{"role": "system", "content": "Be brief."}, {"role": "user", "content": "Hello"}],
    [{"role": "system", "content": "Sys \"quoted\" \n newline"}, {"role": "user", "content": '{"a":["é","日本"],"b":null}'}],
]

def render_templates(tok_ids) -> list:
    """Render the pinned chat template exactly as Transformers does (generation prompt on, thinking off)."""
    import jinja2
    from jinja2.ext import Extension
    from jinja2 import nodes

    class Generation(Extension):
        tags = {"generation"}
        def parse(self, parser):
            lineno = next(parser.stream).lineno
            body = parser.parse_statements(["name:endgeneration"], drop_needle=True)
            return nodes.CallBlock(self.call_method("_pass"), [], [], body).set_lineno(lineno)
        def _pass(self, caller):
            return caller()

    env = jinja2.Environment(extensions=[Generation, "jinja2.ext.loopcontrols"])
    env.globals["raise_exception"] = lambda m: (_ for _ in ()).throw(ValueError(m))
    template = env.from_string((ROOT / "vendor/lfm3/chat_template.jinja/0000.part").read_text(encoding="utf-8"))
    out = []
    for messages in MESSAGES:
        text = template.render(messages=messages, bos_token="<|startoftext|>", add_generation_prompt=True, enable_thinking=False)
        out.append({"messages": messages, "text": text, "ids": tok_ids(text)})
    return out

def main() -> None:
    parts = sorted((ROOT / "vendor/lfm3/tokenizer.json").glob("*.part"))
    path = ROOT / "tests/fixtures/_tokenizer.json"
    path.write_bytes(b"".join(p.read_bytes() for p in parts))
    try:
        tok = Tokenizer.from_file(str(path))
    finally:
        path.unlink()
    encoded = [{"text": t, "ids": tok.encode(t, add_special_tokens=False).ids} for t in TEXTS]
    (ROOT / "tests/fixtures/tokenizer-golden.json").write_text(json.dumps(encoded, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    (ROOT / "tests/fixtures/chat-template-golden.json").write_text(
        json.dumps(render_templates(lambda t: tok.encode(t, add_special_tokens=False).ids), ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    decoded = [{"ids": e["ids"], "text": tok.decode(e["ids"], skip_special_tokens=True)} for e in encoded]
    (ROOT / "tests/fixtures/tokenizer-decode-golden.json").write_text(json.dumps(decoded, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
