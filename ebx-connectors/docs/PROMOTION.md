# Promotion between environments: the provider contract

Version 1.0.0 of the contract `ebx-promotion.provider`.

The screens "Export for another environment" and "Import from another environment" of ebx-connectors move configuration from
one ON EBX environment to another (development → test → production), one piece at a time. Connectors hosts the screens; every
accelerator module that has configuration worth moving is a **provider**: it says what it has, writes the chosen items, checks a
file without writing, and imports it. Connectors never reads another module's tables, and no module reads Connectors' tables.

## 1. Transport

Each provider registers, at repository startup, one MBean of the platform MBean server:

```
com.on.ebx.promotion:type=Provider,module=<module name of module.xml>
```

and unregisters it when the module stops (a stale registration pins a stopped class loader). Its management interface uses JDK
types only, so a module of another web application calls it by reflection without sharing a class:

```java
public interface PromotionProviderMBean
{
	String getModule();            // the module name, same as in the ObjectName
	String getContractVersion();   // "1.0.0" for this document
	String handle(Object session, String request);
}
```

`session` is the caller's `com.orchestranetworks.service.Session` (EBX classes are loaded once by Tomcat's common class loader, so
it IS a Session in the provider). Every operation runs **with that session's rights**: a person who cannot read a row does not see
it in the inventory, and an import writes nothing the person may not write. `handle` never throws; it sets its own context class
loader around its work.

`request` and the answer are JSON text:

```json
{"method": "inventory", "params": { }}
→ {"result": { }}                          on success
→ {"error": {"type": "INVALID_REQUEST", "message": "…"}}   otherwise
```

Error types: `INVALID_REQUEST` (shape), `FORBIDDEN` (the session lacks the module's right), `UNAVAILABLE` (the module's dataset is
missing), `INTERNAL` (unexpected; message without stack). Messages are in English and say what to do.

`-Debx.<module short name>.promotion=false` makes a provider not register at all.

## 2. Items and keys

Everything a provider offers is an **item**: `{"kind", "key", "label"}`.

- `kind`: a short code of the provider (`flow`, `connection`, `form`, `explorer`, `homePage`, `source`, `glossaryTerm`…).
- `key`: a **business key that is the same in every environment**: never an auto-increment number. When the table's key is a
  number, the provider builds the key from fields that identify the row (`model|table` for a form, `model|table|label` for an
  explorer…). A provider refuses to export two items with the same key and says so.
- `label`: what a person reads.

Optional on an inventory item: `group` (a heading the picker groups items under, e.g. the connection of a flow, the model of a
form), `detail` (one line under the label), `dependsOn` (list of `{"module", "kind", "key"}` this item needs on the target:
another item of the same provider or of another module; the screen offers to add them).

**References inside an exported item are written by key, never by number**: an item that points at another item (a perspective
entry at an explorer, a home page tile at an explorer, a catalog source at its flows) writes the other item's key, and the import
resolves it back to the target's number. A reference that cannot be resolved on the target is a **warning** of the check (never a
silent drop), or an error when the item is useless without it.

## 3. Operations

### describe
No params. Result: `{"module", "label", "version", "contract": "1.0.0", "kinds": [{"kind", "label", "plural"}]}`. `label` and
the kind labels in the session's locale. No right needed beyond a session.

### inventory
No params. Result: `{"items": [item…]}` with `group`, `detail`, `dependsOn` as known. Read only, with the session's rights.

### export
Params: `{"items": [{"kind", "key"}…]}`. Result:
```json
{"section": {"module": "…", "version": "<module version>", "contract": "1.0.0",
             "items": [{"kind", "key", "label", "hash", "dependsOn": [...], "data": { … }}]},
 "missing": ["kind key", …],
 "secrets": [{"kind", "key", "label", "names": ["password", …]}]}
```
`data` is whatever the provider needs to recreate the item, **without any secret** (a secret is written `"TO_BE_SET"`, and
`secrets` lists, per item, the secrets that hold a value here). `hash` is a SHA-256 (hex) of `data` written canonically (sorted
keys), so the target can tell an item it already has unchanged. On check and import the provider hashes the `data` it receives
(never trusts the `hash` written next to it), as it would write it here (dataspaces changed as the options ask), and compares it
with the same hash of its own item: equal is `unchanged`. **An item whose `data` no longer matches its `hash` was edited in the file
after the export: it is imported as edited, never refused for that, and the check gives a warning naming it** (the same rule for every
provider). Exporting an item does not export its dependencies: the screen
asks for them separately.

### check
Params: `{"section": <section of export>, "options": {"keepExisting": true|false, "dataspaces": {"<source>": "<target or empty>"}}}`.
**Writes nothing and logs nothing** (never a write procedure rolled back by an exception: EBX logs those as errors). Result:
```json
{"items": [{"kind", "key", "label", "action": "created|updated|unchanged|kept|refused", "note": "…"}],
 "warnings": ["…"], "secretsToEnter": ["kind key"], "dataspaces": [{"name", "exists"}], "error": "…"}
```
- `created`: not on the target. `updated`: on the target and different. `unchanged`: same hash. `kept`: on the target, different,
  and `keepExisting` asks to leave such items alone (a provider says in its documentation which kinds follow `keepExisting`; for
  most kinds it means "only create what is missing").
- `refused`: this item would not be written (its `note` says why); `error`: nothing at all would be written.
- `dataspaces` (option): a provider whose items name dataspaces applies the change before deciding; an item naming a dataspace
  that does not exist on the target is a warning.
- `dataspaces` (result): the dataspaces the section names, AS WRITTEN IN THE FILE (before the change), with `exists` on the
  target; `""` is "no dataspace" (generic). The import screen lists them so that the person can change each one, then checks
  again. A provider whose items name no dataspace returns an empty list.

### import
Same params as `check`, same result. Writes everything in **one procedure** (all or nothing for the provider's section), with the
session's rights, triggers as the provider needs. An item `unchanged` or `kept` is not written. The result must equal what the
check announced for the same section and options.

## 4. The file

```json
{"format": "ebx-promotion", "version": 1, "exportedAt": "2026-12-03T17:00:00",
 "sections": [ {"module": "ebx-connectors", …}, {"module": "ebx-data-catalog", …}, {"module": "ebx-layout-designer", …} ]}
```
The import screen runs the sections in this order: `ebx-connectors`, `ebx-data-catalog`, `ebx-layout-designer`, then the others
by module name, so that what an item depends on exists before it. A section whose module is not installed on the target is shown
and skipped. The import stops at the first section whose import fails (a provider's `error`, or the call refused): the sections
before it are written, the ones after it are not run. Every section receives the same `options`. A document of `ConfigTransfer` alone (`"format": "ebx-connectors-config"`) is still read as the Connectors section.

## 5. What each provider offers (1.0.0)

| Module | Kinds | Key | Notes |
|---|---|---|---|
| ebx-connectors | `connection`, `flow` | connection id; root mapping `label` | the existing `ConfigTransfer` document; `keepExisting` keeps connections |
| ebx-layout-designer | `form`, `explorer`, `homePage` | `model\|table`; `model\|table\|label`; page `code` | explorer references by key; personal pages, reads and favourites are never moved |
| ebx-data-catalog | see that module's documentation | business codes | a source depends on its Connectors flows |
