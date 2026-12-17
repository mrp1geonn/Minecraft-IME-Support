package com.mrp1geonn.imesupport.util;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.windows.WindowsLibrary;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight cross-platform OS detector.
 * - Windows: reads the exact full ProductName from Windows Registry
 *   (HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion) via advapi32.dll — supports stock
 *   Windows 7/8/10/11 AND custom Windows editions (AtlasOS, ReviOS, LTSC, etc.) with zero subprocesses.
 * - Linux: reads full PRETTY_NAME from /etc/os-release.
 * - macOS: reads full macOS version string.
 */
public final class PlatformDetector {
	private static String cachedOsDisplay;

	private PlatformDetector() {
	}

	public static String getExactOsDisplay() {
		if (cachedOsDisplay != null) {
			return cachedOsDisplay;
		}
		cachedOsDisplay = detect();
		return cachedOsDisplay;
	}

	private static String detect() {
		String osName = System.getProperty("os.name", "Unknown").trim();
		String lower = osName.toLowerCase(Locale.ROOT);
		String osVer = System.getProperty("os.version", "").trim();

		// 1. Windows: read exact full OS edition name directly from Windows Registry
		if (lower.contains("win")) {
			String regName = WinRegistryReader.readFullWindowsName();
			if (regName != null && !regName.isEmpty()) {
				return regName;
			}
			return osName.isEmpty() ? "Windows" : osName;
		}

		// 2. macOS full version (e.g. "macOS 15.2")
		if (lower.contains("mac") || lower.contains("darwin")) {
			return osVer.isEmpty() ? "macOS" : "macOS " + osVer;
		}

		// 3. Linux full PRETTY_NAME from /etc/os-release (e.g. "Ubuntu 24.04.1 LTS", "Arch Linux")
		if (lower.contains("nux") || lower.contains("nix")) {
			String distro = readLinuxPrettyName();
			if (distro != null && !distro.isEmpty()) {
				return distro;
			}
			return osVer.isEmpty() ? "Linux" : "Linux " + osVer;
		}

		return osVer.isEmpty() ? osName : osName + " " + osVer;
	}

	private static String readLinuxPrettyName() {
		Path osRelease = Path.of("/etc/os-release");
		if (!Files.isReadable(osRelease)) {
			return null;
		}
		try {
			List<String> lines = Files.readAllLines(osRelease);
			String pretty = null;
			String name = null;
			String ver = null;
			for (String line : lines) {
				if (line.startsWith("PRETTY_NAME=")) {
					pretty = unquote(line.substring(12));
				} else if (line.startsWith("NAME=")) {
					name = unquote(line.substring(5));
				} else if (line.startsWith("VERSION=")) {
					ver = unquote(line.substring(8));
				}
			}
			if (pretty != null && !pretty.isEmpty()) {
				return pretty;
			}
			if (name != null && !name.isEmpty()) {
				return (ver != null && !ver.isEmpty()) ? (name + " " + ver) : name;
			}
		} catch (Exception ignored) {
		}
		return null;
	}

	private static String unquote(String s) {
		String trimmed = s.trim();
		if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
			return trimmed.substring(1, trimmed.length() - 1);
		}
		return trimmed;
	}

	/**
	 * Strictly lazy-loaded on Windows only so non-Windows OSes never reference WindowsLibrary.
	 */
	private static final class WinRegistryReader {
		// Sign-extended 64-bit HKEY_LOCAL_MACHINE ((HKEY)(ULONG_PTR)((LONG)0x80000002))
		private static final long HKEY_LOCAL_MACHINE = 0xFFFFFFFF80000002L;
		private static final int KEY_READ = 0x20019;
		private static final String SUBKEY = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion";

		static String readFullWindowsName() {
			WindowsLibrary advapi32 = null;
			long hKey = 0L;
			long pRegCloseKey = 0L;
			try {
				advapi32 = new WindowsLibrary("advapi32.dll");
				long pRegOpenKeyExW = advapi32.getFunctionAddress("RegOpenKeyExW");
				long pRegQueryValueExW = advapi32.getFunctionAddress("RegQueryValueExW");
				pRegCloseKey = advapi32.getFunctionAddress("RegCloseKey");
				if (pRegOpenKeyExW == 0L || pRegQueryValueExW == 0L || pRegCloseKey == 0L) {
					return null;
				}
				try (MemoryStack stack = MemoryStack.stackPush()) {
					ByteBuffer subKeyBuf = stack.UTF16(SUBKEY);
					PointerBuffer phKey = stack.mallocPointer(1);
					int err = (int) JNI.callPPPP(
							HKEY_LOCAL_MACHINE,
							MemoryUtil.memAddress(subKeyBuf),
							0,
							KEY_READ,
							MemoryUtil.memAddress(phKey),
							pRegOpenKeyExW
					);
					if (err != 0 || phKey.get(0) == 0L) {
						return null;
					}
					hKey = phKey.get(0);

					String productName = queryRegSz(stack, hKey, "ProductName", pRegQueryValueExW);
					if (productName == null || productName.isEmpty()) {
						return null;
					}
					// Microsoft leaves "Windows 10 ..." in ProductName on stock Windows 11 (build >= 22000).
					// Fix ONLY literal "Windows 10" prefix when build >= 22000; preserve custom OS names verbatim!
					if (productName.startsWith("Windows 10")) {
						String buildStr = queryRegSz(stack, hKey, "CurrentBuildNumber", pRegQueryValueExW);
						if (buildStr != null) {
							try {
								if (Integer.parseInt(buildStr.trim()) >= 22000) {
									productName = "Windows 11" + productName.substring("Windows 10".length());
								}
							} catch (NumberFormatException ignored) {
							}
						}
					}
					return productName.trim();
				}
			} catch (Throwable ignored) {
				return null;
			} finally {
				if (hKey != 0L && pRegCloseKey != 0L) {
					try {
						JNI.callPI(hKey, pRegCloseKey);
					} catch (Throwable ignored) {
					}
				}
				if (advapi32 != null) {
					advapi32.free();
				}
			}
		}

		private static String queryRegSz(MemoryStack stack, long hKey, String valueName, long pRegQueryValueExW) {
			ByteBuffer nameBuf = stack.UTF16(valueName);
			IntBuffer typeBuf = stack.mallocInt(1);
			IntBuffer sizeBuf = stack.ints(512);
			ByteBuffer dataBuf = stack.calloc(512);
			int err = JNI.callPPPPPPI(
					hKey,
					MemoryUtil.memAddress(nameBuf),
					0L,
					MemoryUtil.memAddress(typeBuf),
					MemoryUtil.memAddress(dataBuf),
					MemoryUtil.memAddress(sizeBuf),
					pRegQueryValueExW
			);
			if (err != 0) {
				return null;
			}
			int byteLen = Math.min(sizeBuf.get(0), 512);
			if (byteLen < 2) {
				return null;
			}
			int charCount = byteLen / 2;
			StringBuilder sb = new StringBuilder(charCount);
			for (int i = 0; i < charCount; i++) {
				char c = dataBuf.getChar(i * 2);
				if (c == 0) {
					break;
				}
				sb.append(c);
			}
			return sb.toString();
		}
	}
}
