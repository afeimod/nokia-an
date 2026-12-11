#!/usr/bin/env python3
"""Independently check the actual MIX_PROBES partition against RGB565 arithmetic.

No source mutation. The no-key proof compares every pair of alpha values in
0..=256; keyed counterexamples are reported separately and are not passes for
production keyed drawing.
"""
import argparse
import ast
from collections import defaultdict
import hashlib
import json
from pathlib import Path
import re


def integer(expression):
    node = ast.parse(expression.strip(), mode="eval").body
    if isinstance(node, ast.Constant) and isinstance(node.value, int):
        return node.value
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.LShift):
        return integer(ast.unparse(node.left)) << integer(ast.unparse(node.right))
    raise ValueError(f"Unsupported probe expression: {expression}")


def read_probes(source):
    text = source.read_text()
    direct = re.search(r"const MIX_PROBES:\s*\[\(u16, u16\);\s*(\d+)\]\s*=\s*\[(.*?)\];", text, re.S)
    if direct:
        pairs = [(integer(d), integer(s)) for d, s in re.findall(r"\(([^,]+),\s*([^\)]+)\)", direct.group(2))]
        assert len(pairs) == int(direct.group(1)), "Probe parser lost entries"
        return pairs
    green = re.search(r"const MIX_GREEN_PROBES:.*?= \[(.*?)\];", text, re.S)
    tagged = re.search(r"const MIX_PROBES:\s*\[\(u16, u16\);\s*22\]\s*=\s*\{(.*?)\n\};", text, re.S)
    if green is None or tagged is None:
        raise ValueError("Unknown MIX_PROBES construction; inspect the implementation")
    compact = re.sub(r"\s+", "", tagged.group(1))
    expected = (
        "letmutprobes=[(0u16,0u16);22];letmutindex=0;"
        "whileindex<MIX_GREEN_PROBES.len(){"
        "let(destination,source)=MIX_GREEN_PROBES[index];"
        "probes[index*2]=((destination<<5)|0,(source<<5)|0);"
        "probes[index*2+1]=((destination<<5)|1,(source<<5)|1);"
        "index+=1;}probes"
    )
    assert compact == expected, "Tagged-probe constructor changed; parser must be reviewed"
    base = [(integer(d), integer(s)) for d, s in re.findall(r"\(([^,]+),\s*([^\)]+)\)", green.group(1))]
    assert len(base) == 11
    return [((d << 5) | tag, (s << 5) | tag) for d, s in base for tag in [0, 1]]


def mix(destination, source, alpha):
    # Independent channel equation, including the production u16 packing.
    return sum((((destination >> shift & mask) * (256 - alpha)
                 + (source >> shift & mask) * alpha) // 256) << shift
               for shift, mask in [(11, 31), (5, 63), (0, 31)]) & 0xffff


def full_signature(alpha):
    # C_a(d,s) = d + floor((s-d)*a/256). Every possible channel delta
    # belongs to [-63,63], and green realizes every one of those deltas.
    return tuple(delta * alpha // 256 for delta in range(-63, 64))


def partition(signatures):
    groups = defaultdict(list)
    for alpha, signature in enumerate(signatures):
        groups[signature].append(alpha)
    return sorted(groups.values())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=Path(__file__).resolve().parents[1] / "build/wipi-source/wie_wipi_c/src/api/graphics/pixel_op.rs")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    probes = read_probes(args.source)
    full = partition([full_signature(a) for a in range(257)])
    observed = partition([tuple(mix(d, s, a) for d, s in probes) for a in range(257)])
    reversed_observed = partition([tuple(mix(s, d, a) for d, s in probes) for a in range(257)])
    old_probes = [(0xffff, 0x0000), (0x0000, 0xffff)]
    old = partition([tuple(mix(d, s, a) for d, s in old_probes) for a in range(257)])
    assert observed == full, "MIX_PROBES fail the full no-key RGB565 partition"
    assert reversed_observed == full, "MIX_PROBES fail the reversed no-key partition"
    risks = []
    keyed_cases = 0
    for source_first in [False, True]:
        arguments = [(s, d) if source_first else (d, s) for d, s in probes]
        for key in sorted({b for _, b in arguments}):
            keyed_cases += 1
            keyed = partition([tuple(a if b == key else mix(a, b, alpha) for a, b in arguments) for alpha in range(257)])
            ambiguous = [group for group in keyed if len({full_signature(a) for a in group}) > 1]
            if ambiguous:
                risks.append({"source_first": source_first, "key": f"0x{key:04x}", "classes": len(keyed), "inequivalent_alpha_collisions": ambiguous})
    result = {
        "source": str(args.source.resolve()),
        "source_sha256": hashlib.sha256(args.source.read_bytes()).hexdigest(),
        "alpha_domain": [0, 256],
        "pair_checks": 257 * 256 // 2,
        "channel_delta_domain": [-63, 63],
        "probe_count": len(probes),
        "probes": [[f"0x{d:04x}", f"0x{s:04x}"] for d, s in probes],
        "all_channel_equivalence_classes": len(full),
        "probe_classes": len(observed),
        "source_first_probe_classes": len(reversed_observed),
        "old_two_probe_classes": len(old),
        "equivalent_alpha_groups": [group for group in full if len(group) > 1],
        "no_key_partition_proof": "PASS",
        "key_on_probe_cases": keyed_cases,
        "key_on_probe_coverage": "FAIL" if risks else "PASS",
        "key_on_probe_counterexamples": risks,
        "old_pair_witness": {"alpha128": [f"0x{mix(d,s,128):04x}" for d,s in old_probes],
                             "alpha129": [f"0x{mix(d,s,129):04x}" for d,s in old_probes],
                             "draw_green60_over_black128": f"0x{mix(60 << 5,0,128):04x}",
                             "draw_green60_over_black129": f"0x{mix(60 << 5,0,129):04x}"},
    }
    output = json.dumps(result, indent=2) + "\n"
    if args.output:
        args.output.write_text(output)
    print(output, end="")


if __name__ == "__main__":
    main()
