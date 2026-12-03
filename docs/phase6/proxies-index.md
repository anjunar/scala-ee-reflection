# Phase 6a-P: proxies and the index

<!-- WORKING DRAFT: sections are filled in as the items are built. -->

| | |
|---|---|
| Date | 2026-12-03 |
| Scope | Phase 6a, part P: `Reflection.ofInstance` with generated proxies (1), proxy reasons once in the index (2), the form selection of class proxies (3), CDI requirements RR-3, RR-12, RR-15, RR-19, RR-21, RR-24, RR-28, RR-29 (4), the open points of 11.7 of `docs/proxies/generated-proxies.md` (5), phase-5 leftovers (6) |
| Branch | `claude/phase6a-proxies-468b73`, cut from `master` at `5345ed4` |

## Decisions (working list)

Every decision below was taken as recommended, on the owner's instruction of 2026-12-03.

| # | Decision | Rejected alternative | Why |
|---|---|---|---|
| P-1 | `Reflection.ofInstance` of an intercepted instance (S4) and of a delegating class proxy (S5) is the descriptor of the class the generated class extends, the bean class, read from `getSuperclass` (no call on the proxy, so also during an S4 constructor and for a target-less proxy); a trait proxy gives `None` | The target's descriptor for a delegating proxy; the trait's descriptor for a single-trait shape | `ofInstance` names the class the value is an instance of (`isInstance` agrees); resolving the target would call the `TargetSource` (contextual lookup, side effects) and fails target-less; a multi-trait shape has no single descriptor |
| P-2 | New `ProxyFactory.proxyShapeOf(value)`: the shape of a delegating proxy (trait or S5, contextual or target-less); `None` for an S4 instance, a plain value, an S4 instance under construction | No new method (frameworks keep the shape themselves) | CDI and tools must tell a client proxy from an intercepted instance from a bean; the handle knows its shape at no cost |
| P-3 | Proxy reasons (`x q`, `x u`, `x v`) become symbols of the index's symbol table, after every other symbol, referenced by the new sub-tags `x Q`, `x U`, `x V`; the reader accepts both forms | Keep writing `x q/u/v` beside the new ones for readers of before; a separate reason table `x r` | Additive under ABI 4 without the old form's bytes; a reader of before skips the new records and reports "no reason recorded", which is only a poorer message; the symbol table is the index's one string table |
