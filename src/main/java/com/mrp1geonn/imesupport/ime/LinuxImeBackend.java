package com.mrp1geonn.imesupport.ime;

import com.mrp1geonn.imesupport.IMESupportClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native Linux IME backend supporting Fcitx5, Fcitx4, and IBus (both X11 and Wayland).
 *
 * - Runs framework detection and all IME queries strictly on a single low-priority background thread
 *   so the Minecraft render thread is NEVER blocked (zero startup stall, zero FPS impact).
 * - Auto-switches CJK IME off during gameplay (so WASD never trigger CJK composition) and restores
 *   the user's active IME engine when entering text fields or exiting the game.
 * - Preserves non-US XKB layouts on IBus instead of forcing xkb:us::eng blindly.
 * - Restores user's IME untouched when passthrough mode is active (mod toggle OFF).
 * - Reports live layout badge (JP あ / JP ア / JP A / ZH 中 / KO 한 / RU / EN) while focused.
 */
public final class LinuxImeBackend implements ImeBackend {
	private static final long LAYOUT_POLL_MS = 750L;
	private static final Pattern XKB_ENGINE_PATTERN = Pattern.compile("'(xkb:[^']+)'");

	private enum Framework {
		NONE,
		FCITX5,
		FCITX,
		IBUS
	}

	private volatile Framework framework = Framework.NONE;
	private volatile String fcitxCmd;
	private boolean attached;
	private volatile boolean passthrough;
	private Boolean lastActive;
	private volatile boolean pollingActive;
	private volatile boolean shutdownRequested;

	private volatile String savedIbusEngine;
	private volatile String fallbackIbusXkbEngine = "xkb:us::eng";
	private volatile boolean savedFcitxActive;
	private volatile String cachedLayoutBadge = "";

	private Thread workerThread;
	private final Object signalLock = new Object();
	private volatile Boolean pendingActiveTarget;
	private volatile boolean pendingRefresh;

	@Override
	public boolean attach(long glfwWindow) {
		if (this.attached) {
			return true;
		}
		this.attached = true;
		this.shutdownRequested = false;
		this.workerThread = new Thread(this::workerLoop, "IMESupport-Linux");
		this.workerThread.setDaemon(true);
		this.workerThread.setPriority(Thread.MIN_PRIORITY);
		this.workerThread.start();
		return true;
	}

	private void detectFramework() {
		String env = (safeEnv("XMODIFIERS") + " " + safeEnv("GTK_IM_MODULE") + " " + safeEnv("QT_IM_MODULE"))
				.toLowerCase(Locale.ROOT);
		if (env.contains("fcitx")) {
			if (commandWorks("fcitx5-remote")) {
				this.framework = Framework.FCITX5;
				this.fcitxCmd = "fcitx5-remote";
				return;
			}
			if (commandWorks("fcitx-remote")) {
				this.framework = Framework.FCITX;
				this.fcitxCmd = "fcitx-remote";
				return;
			}
		}
		if (env.contains("ibus") && commandWorks("ibus", "engine")) {
			this.framework = Framework.IBUS;
			detectIbusXkbFallback();
			return;
		}
		if (commandWorks("fcitx5-remote")) {
			this.framework = Framework.FCITX5;
			this.fcitxCmd = "fcitx5-remote";
		} else if (commandWorks("ibus", "engine")) {
			this.framework = Framework.IBUS;
			detectIbusXkbFallback();
		} else if (commandWorks("fcitx-remote")) {
			this.framework = Framework.FCITX;
			this.fcitxCmd = "fcitx-remote";
		}
	}

	private void detectIbusXkbFallback() {
		// Prefer whatever direct xkb:* keyboard layout the user actually has configured in IBus
		String cur = runShort("ibus", "engine");
		if (cur != null && isDirectXkbEngine(cur)) {
			this.fallbackIbusXkbEngine = cur;
			return;
		}
		String preloaded = runShort("gsettings", "get", "org.freedesktop.ibus.general", "preload-engines");
		if (preloaded != null && !preloaded.isEmpty()) {
			Matcher m = XKB_ENGINE_PATTERN.matcher(preloaded);
			if (m.find()) {
				this.fallbackIbusXkbEngine = m.group(1);
			}
		}
	}

	private static String safeEnv(String key) {
		String v = System.getenv(key);
		return v != null ? v : "";
	}

	private void workerLoop() {
		detectFramework();
		if (this.framework == Framework.NONE || this.shutdownRequested) {
			return;
		}
		IMESupportClient.LOGGER.info("Linux {} IME backend attached", this.framework);

		while (!this.shutdownRequested) {
			Boolean target;
			boolean doRefresh;
			synchronized (this.signalLock) {
				target = this.pendingActiveTarget;
				this.pendingActiveTarget = null;
				doRefresh = this.pendingRefresh;
				this.pendingRefresh = false;
				if (target == null && !doRefresh) {
					try {
						if (this.pollingActive && !this.passthrough) {
							this.signalLock.wait(LAYOUT_POLL_MS);
						} else {
							this.signalLock.wait();
						}
					} catch (InterruptedException ignored) {
						if (this.shutdownRequested) {
							return;
						}
					}
					target = this.pendingActiveTarget;
					this.pendingActiveTarget = null;
					doRefresh = this.pendingRefresh || (this.pollingActive && !this.passthrough);
					this.pendingRefresh = false;
				}
			}
			if (this.shutdownRequested) {
				return;
			}
			if (target != null) {
				applyNativeState(target);
			}
			if (doRefresh && this.pollingActive && !this.passthrough) {
				this.cachedLayoutBadge = queryBadge();
			}
		}
	}

	private void applyNativeState(boolean activate) {
		if (this.framework == Framework.FCITX5 || this.framework == Framework.FCITX) {
			if (!activate) {
				String state = runShort(this.fcitxCmd);
				this.savedFcitxActive = "2".equals(state);
				if (this.savedFcitxActive) {
					runShort(this.fcitxCmd, "-c");
				}
			} else if (this.savedFcitxActive) {
				runShort(this.fcitxCmd, "-o");
				this.savedFcitxActive = false;
			}
		} else if (this.framework == Framework.IBUS) {
			if (!activate) {
				String cur = runShort("ibus", "engine");
				if (cur != null && !cur.isEmpty()) {
					if (isDirectXkbEngine(cur)) {
						this.fallbackIbusXkbEngine = cur;
					} else {
						this.savedIbusEngine = cur;
						runShort("ibus", "engine", this.fallbackIbusXkbEngine);
					}
				}
			} else if (this.savedIbusEngine != null && !this.savedIbusEngine.isEmpty()) {
				String toRestore = this.savedIbusEngine;
				this.savedIbusEngine = null;
				runShort("ibus", "engine", toRestore);
			}
		}
	}

	private String queryBadge() {
		String engine = null;
		if (this.framework == Framework.FCITX5) {
			String state = runShort("fcitx5-remote");
			engine = runShort("fcitx5-remote", "-n");
			if (!"2".equals(state) && engine != null && !engine.toLowerCase(Locale.ROOT).startsWith("keyboard-")) {
				// Fcitx5 is currently inactive (direct Latin), reflect that cleanly for CJK engines
				String badge = mapEngineToBadge(engine);
				if (badge.startsWith("JP ")) return "JP A";
				if (badge.startsWith("ZH ")) return "ZH EN";
				if (badge.startsWith("KO ")) return "KO EN";
			}
		} else if (this.framework == Framework.FCITX) {
			String st = runShort("fcitx-remote");
			return "2".equals(st) ? "IME" : "EN";
		} else if (this.framework == Framework.IBUS) {
			engine = runShort("ibus", "engine");
		}
		return mapEngineToBadge(engine);
	}

	private static String mapEngineToBadge(String engine) {
		if (engine == null || engine.isEmpty()) {
			return "";
		}
		String low = engine.toLowerCase(Locale.ROOT);

		// 1. Direct XKB / keyboard layouts first so e.g. "xkb:jp::jpn" or "xkb:ua::ukr" never trigger CJK IME badges
		if (low.startsWith("xkb:") || low.startsWith("keyboard-")) {
			if (low.contains("xkb:jp") || low.startsWith("keyboard-jp")) return "JP A";
			if (low.contains("xkb:ru") || low.startsWith("keyboard-ru")) return "RU";
			if (low.contains("xkb:ua") || low.startsWith("keyboard-ua") || low.contains("ukrainian")) return "UK";
			if (low.contains("xkb:de") || low.startsWith("keyboard-de")) return "DE";
			if (low.contains("xkb:fr") || low.startsWith("keyboard-fr")) return "FR";
			if (low.contains("xkb:es") || low.startsWith("keyboard-es")) return "ES";
			if (low.contains("xkb:pl") || low.startsWith("keyboard-pl")) return "PL";
			if (low.contains("xkb:it") || low.startsWith("keyboard-it")) return "IT";
			if (low.contains("xkb:pt") || low.startsWith("keyboard-pt")) return "PT";
			if (low.contains("xkb:tr") || low.startsWith("keyboard-tr")) return "TR";
			if (low.contains("xkb:kr") || low.startsWith("keyboard-kr")) return "KO EN";
			if (low.contains("xkb:cn") || low.startsWith("keyboard-cn")) return "ZH EN";
			if (low.contains("xkb:us") || low.contains("xkb:gb") || low.startsWith("keyboard-us")
					|| low.startsWith("keyboard-gb") || low.contains(":eng")) {
				return "EN";
			}
			return "";
		}

		// 2. CJK IME engines (Fcitx5 & IBus)
		if (low.contains("mozc") || low.contains("anthy") || low.contains("kkc") || low.contains("skk")
				|| low.contains("japanese") || low.equals("jp")) {
			return low.contains("katakana") ? "JP ア" : "JP あ";
		}
		if (low.contains("pinyin") || low.contains("rime") || low.contains("chewing") || low.contains("wubi")
				|| low.contains("cangjie") || low.contains("bopomofo") || low.contains("shuangpin")
				|| low.contains("zhuyin") || low.contains("chinese")) {
			return "ZH 中";
		}
		if (low.contains("hangul") || low.contains("korean") || low.contains("nabi") || low.equals("kr")) {
			return "KO 한";
		}
		if (low.contains("unikey") || low.contains("bamboo") || low.contains("vietnamese")) {
			return "VI";
		}
		if (low.contains("russian")) return "RU";
		if (low.contains("ukrainian")) return "UK";
		return "";
	}

	private static boolean isDirectXkbEngine(String engine) {
		String low = engine.toLowerCase(Locale.ROOT);
		return low.startsWith("xkb:") || low.startsWith("keyboard-");
	}

	private static boolean commandWorks(String... cmd) {
		return runShort(cmd) != null;
	}

	private static String runShort(String... cmd) {
		Process proc = null;
		try {
			proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
			if (!proc.waitFor(250L, TimeUnit.MILLISECONDS)) {
				proc.destroyForcibly();
				return null;
			}
			if (proc.exitValue() != 0) {
				return null;
			}
			try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
				String line = r.readLine();
				return line != null ? line.trim() : "";
			}
		} catch (Throwable ignored) {
			if (proc != null) {
				proc.destroyForcibly();
			}
			return null;
		} finally {
			if (proc != null) {
				if (proc.isAlive()) {
					proc.destroyForcibly();
				}
				closeQuietly(proc.getInputStream());
				closeQuietly(proc.getOutputStream());
				closeQuietly(proc.getErrorStream());
			}
		}
	}

	private static void closeQuietly(AutoCloseable c) {
		if (c != null) {
			try {
				c.close();
			} catch (Throwable ignored) {
			}
		}
	}

	@Override
	public void setPassthrough(boolean passthrough) {
		if (!this.attached || this.passthrough == passthrough) {
			this.passthrough = passthrough;
			return;
		}
		this.passthrough = passthrough;
		this.lastActive = null;
		if (passthrough) {
			this.pollingActive = false;
			synchronized (this.signalLock) {
				this.pendingActiveTarget = Boolean.TRUE;
				this.signalLock.notifyAll();
			}
		}
	}

	@Override
	public void setImeActive(boolean active) {
		if (!this.attached || this.passthrough) {
			return;
		}
		if (this.lastActive != null && this.lastActive == active) {
			return;
		}
		this.lastActive = active;
		this.pollingActive = active;
		synchronized (this.signalLock) {
			this.pendingActiveTarget = active;
			this.pendingRefresh = active;
			this.signalLock.notifyAll();
		}
	}

	@Override
	public void updateCaretNormalized(double normX, double normY, double normLineHeight) {
	}

	@Override
	public String getPreeditText() {
		return "";
	}

	@Override
	public int getPreeditCursor() {
		return 0;
	}

	@Override
	public CandidateListState getCandidates() {
		return CandidateListState.EMPTY;
	}

	@Override
	public boolean selectCandidate(int indexInPage) {
		return false;
	}

	@Override
	public String getLayoutBadge() {
		return (!this.attached || this.passthrough || this.framework == Framework.NONE) ? "" : this.cachedLayoutBadge;
	}

	@Override
	public void shutdown() {
		this.shutdownRequested = true;
		synchronized (this.signalLock) {
			this.signalLock.notifyAll();
		}
		Thread worker = this.workerThread;
		if (worker != null) {
			worker.interrupt();
			try {
				worker.join(350L);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
			this.workerThread = null;
		}
		// Restore user's IME if Minecraft exited while gameplay had temporarily deactivated it
		if (this.framework != Framework.NONE && (this.savedFcitxActive || this.savedIbusEngine != null)) {
			try {
				applyNativeState(true);
			} catch (Throwable ignored) {
			}
		}
		this.attached = false;
		this.passthrough = false;
		this.lastActive = null;
		this.pollingActive = false;
		this.cachedLayoutBadge = "";
	}
}
