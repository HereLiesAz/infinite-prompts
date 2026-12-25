"""Build a pinned, real Chromium-in-WASM frame using Side by Side's upstream runtime."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = "https://github.com/michidk/sidebyside.git"
REVISION = "7a10909e824ea3a53c4525fe989615fd407cc80e"
BUN = "1.4.5"  # Upstream uses the v2 lockfile format introduced in Bun 1.4.


def replace_once(source, old, new):
    """Fail closed if an expected upstream integration point changes."""
    if source.count(old) != 1:
        raise ValueError(f"Upstream patch anchor missing or ambiguous: {old[:100]}")
    return source.replace(old, new, 1)


def composer_expression(composer):
    """The send function alone, as a plain function expression for Runtime.evaluate."""
    marker = "export async function fillAndMaybeSubmit"
    if composer.count(marker) != 1:
        raise ValueError("Shared composer implementation changed")
    start = composer.index(marker)
    # Only the top-level closing brace sits in column zero; later exports must not leak in.
    end = composer.index("\n}\n", start) + 2
    return composer[start:end].replace("export ", "", 1)


def patch_guest(source):
    """Add only the parent-validated fixed composer protocol to the pinned VM."""
    target = source / "src" / "vm"
    composer = (ROOT / "extension" / "composer.mjs").read_text()
    # Serialize the original function, not a bundler's rewritten closure.
    expression = composer_expression(composer)
    (target / "infinite-composer.mjs").write_text(composer)
    (target / "infinite-providers.mjs").write_text((ROOT / "app" / "providers.mjs").read_text())
    for name in ("guest-downloads.mjs", "download-evidence.mjs", "grammar.mjs", "feedback.mjs", "providers.mjs"):
        shutil.copy2(ROOT / "app" / name, target / name)
    control_path = target / "control.ts"
    control = control_path.read_text()
    control = replace_once(control, 'import { openWebSocket } from "./ws.ts";', 'import { openWebSocket } from "./ws.ts";\nimport { adapters } from "./infinite-composer.mjs";\nimport { providerPrompt } from "./infinite-providers.mjs";\nconst composerSource = ' + json.dumps(expression) + ';')
    control = replace_once(control, '  navigate(url: string): Promise<void>;', '  navigate(url: string): Promise<void>;\n  sendPrompt?(provider: string, prompt: string, submit: boolean, probe?: boolean): Promise<Json>;')
    control = replace_once(control, '      navigate: async (url) => void (await call("Page.navigate", { url })),', '''      navigate: async (url) => void (await call("Page.navigate", { url })),
      async sendPrompt(provider, prompt, submit, probe = false) {
        if (!Object.hasOwn(adapters, provider)) throw new Error("Unknown provider");
        const expression = "(" + composerSource + ")(" + [adapters[provider], providerPrompt(provider, prompt), submit, probe].map(x => JSON.stringify(x)).join(",") + ")";
        const response = await call("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
        if (response.exceptionDetails) throw new Error("Guest composer evaluation failed");
        const result = (response.result as { value?: Json })?.value;
        if (!result) throw new Error("Guest composer did not respond");
        return result;
      },''')
    control = replace_once(control, 'async function rpc(vm: Vm, path: string) {', 'async function rpc(vm: Vm, path: string, onEvent: (method: string, params: Json) => void = () => {}) {')
    control = replace_once(control, 'error?: unknown; message?: string };' , 'error?: unknown; message?: string; method?: string; params?: Json };')
    control = replace_once(control, '    if (!call) return; // an event', '    if (!call) { if (m.method) onEvent(m.method, m.params ?? {}); return; }')
    control += '''\n/** Observe native Chromium download completion, without exposing URLs or guest paths. */\nexport async function watchDownloads(vm: Vm, onEvent: (method: string, params: Json) => void) {\n  const version = await (await vm.fetch(`http://127.0.0.1:${REMOTE_PORT}/json/version`)).json() as {webSocketDebuggerUrl: string};\n  const conn = await rpc(vm, new URL(version.webSocketDebuggerUrl).pathname, onEvent);\n  try { await conn.call("Browser.setDownloadBehavior", {behavior: "default", eventsEnabled: true}); }\n  catch (error) { conn.close(); throw error; }\n  return conn;\n}\n'''
    control_path.write_text(control)
    main_path = target / "main.ts"
    main = main_path.read_text()
    main = replace_once(main, 'const relays = params.getAll("wisp").length ? params.getAll("wisp") : DEFAULT_RELAYS;', '''const relays = params.getAll("wisp");
if (relays.length !== 1) throw new Error("A trusted relay must be configured");
const endpoint = new URL(relays[0]!);
if (endpoint.username || endpoint.password || endpoint.search || endpoint.hash ||
    !(endpoint.protocol === "wss:" || (endpoint.protocol === "ws:" && ["127.0.0.1", "localhost", "[::1]"].includes(endpoint.hostname)))) {
  throw new Error("Invalid relay");
}''')
    main = replace_once(main, 'import { connectControl, type Control } from "./control.ts";', 'import { connectControl, watchDownloads, type Control } from "./control.ts";\nimport { downloadObserver } from "./guest-downloads.mjs";\nimport { providers } from "./infinite-providers.mjs";')
    main = replace_once(main, '  // Bring the browser to what the page wants:', '''  // Only the owning PWA can request a fixed provider operation. No arbitrary CDP method or script.
  void Promise.all([firstWindow, control]).then(([,c]) => parent.postMessage({type: "infinite-ready", ok: Boolean(c?.sendPrompt)}, location.origin));
  // Keep this independent of prompt control. Browser-level events have no generation ID.
  void control.then(async c => {
    if (!c?.sendPrompt) return;
    try {
      await watchDownloads(booted, downloadObserver(record => parent.postMessage({type:"infinite-download", record}, location.origin)));
      parent.postMessage({type:"infinite-download-ready", ok:true}, location.origin);
    } catch { parent.postMessage({type:"infinite-download-ready", ok:false}, location.origin); }
  });
  let promptBusy = false;
  let confirmedProvider: string | null = null;
  addEventListener("message", async ({source, origin, data}) => {
    if (source !== parent || origin !== location.origin || !["infinite-check","infinite-send"].includes(data?.type)) return;
    if (typeof data.id !== "string" || data.id.length > 80) return;
    const reply = (ok: boolean, message: string, state = "stop") => parent.postMessage({type: "infinite-result", id: data.id, ok, message, state}, location.origin);
    if (promptBusy) return reply(false, "Guest request already running");
    const probe = data.type === "infinite-check";
    if (!Object.hasOwn(providers, data.provider) || (!probe && (typeof data.prompt !== "string" || !data.prompt.trim() || data.prompt.length > 8000))) {
      return reply(false, "Invalid guest request");
    }
    if (!probe && confirmedProvider !== data.provider) return reply(false, "Confirm sign-in and composer first.");
    if (probe) confirmedProvider = null;
    promptBusy = true;
    try {
      const [, remote] = await Promise.all([firstWindow, control]);
      if (!remote?.sendPrompt) throw new Error("Browser control unavailable");
      const result = await remote.sendPrompt(data.provider, probe ? "" : data.prompt, !probe, probe);
      if (result.state === "ready" && probe) { confirmedProvider = data.provider; reply(true, "Visible provider composer ready.", "ready"); }
      else if (result.state === "clicked" && !probe) reply(true, "Submit clicked; provider acceptance not verified.", "clicked");
      else if (result.state === "filled") reply(false, "Prompt inserted but not sent. " + (result.reason || "Inspect the provider."));
      else if (result.state === "waiting") reply(false, "Composer not found. Sign in or open the provider's composer.");
      else reply(false, String(result.reason || "Guest did not submit. Inspect the browser."));
    } catch (err) { reply(false, String((err as Error)?.message ?? err)); }
    finally { promptBusy = false; }
  });

  // Bring the browser to what the page wants:''')
    # Guest browsing and login are isolated from the host's browser profile. Do not send console
    # content to the parent. Do not enable saved guest memory snapshots from URL flags.
    main = replace_once(main, 'const sessions = params.get("sessions") === "1";', 'const sessions = false;')
    main = replace_once(main, 'const benchmarking = params.get("benchmark") === "1";', 'const benchmarking = false;')
    main = replace_once(main, '    if (message) parent.postMessage({ type: "console", browser: browser.id, ...message } satisfies ConsoleMessage, location.origin);', '    // Guest console output stays within the guest frame.')
    main_path.write_text(main)
    html_path = target / "vm.html"
    html = html_path.read_text()
    html = replace_once(html, '<script src="isolation.js"></script>', '<!-- Infinite Prompts owns the isolation service worker. -->')
    html_path.write_text(html)


def build_browser(destination):
    """Build only the Chromium VM frame, with pinned source and frozen dependencies."""
    destination = Path(destination).resolve()
    with tempfile.TemporaryDirectory() as work:
        source = Path(work) / "source"
        source.mkdir()
        def git(*args):
            return subprocess.check_output(["git", *args], cwd=source, text=True).strip()
        git("init", "-q")
        git("remote", "add", "origin", UPSTREAM)
        git("fetch", "--depth=1", "origin", REVISION)
        git("checkout", "--detach", "FETCH_HEAD")
        if git("rev-parse", "HEAD") != REVISION:
            raise ValueError("Browser runtime revision mismatch")
        patch_guest(source)
        bun = ["npm", "exec", "--yes", f"--package=bun@{BUN}", "--", "bun"]
        subprocess.run([*bun, "install", "--frozen-lockfile"], cwd=source, check=True)
        subprocess.run([*bun, "run", "build:vm"], cwd=source, check=True)
        package = json.loads((source / "package.json").read_text())
        public = source / "public"
        staged = Path(work) / "frame"
        staged.mkdir()
        shutil.copy2(public / "vm.html", staged / "vm.html")
        shutil.copytree(public / "vm", staged / "vm", ignore=shutil.ignore_patterns("*.map"))
        (staged / "closures").mkdir()
        shutil.copy2(public / "closures/chromium.json", staged / "closures/chromium.json")
        (staged / "vendor").mkdir()
        for name in ("unkernel", "wland"):
            version = package["dependencies"][name]
            path = Path("vendor") / name / version
            shutil.copytree(public / path, staged / path)
        for name in ("zstddec.wasm", "zstddec-LICENSE"):
            shutil.copy2(public / "vendor" / name, staged / "vendor" / name)
        for name in ("LICENSE-APACHE", "LICENSE-MIT"):
            shutil.copy2(source / name, staged / name)
        (staged / "runtime.json").write_text(json.dumps({"protocol": 3, "source": UPSTREAM, "revision": REVISION, "dependencies": {k: package["dependencies"][k] for k in ("unkernel", "wland")}}, indent=2) + "\n")
        # Keep the old frame on failure; destination is generated, not committed.
        destination.parent.mkdir(parents=True, exist_ok=True)
        if destination.exists():
            shutil.rmtree(destination)
        shutil.copytree(staged, destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["build"])
    parser.add_argument("--output", type=Path, default=ROOT / "app" / "browser-runtime")
    args = parser.parse_args()
    build_browser(args.output)
