package com.mrp1geonn.imesupport.ui;

import com.mrp1geonn.imesupport.config.UiLanguage;

/**
 * Zero-overhead 5-language UI localization (English, Japanese, Simplified Chinese, Korean, Russian).
 * Works cleanly with zero ResourcePack / Fabric API dependency.
 */
public final class I18n {
	private I18n() {
	}

	public static String tr(UiLanguage lang, String ru, String en, String ja, String zh, String ko) {
		return switch (lang) {
			case RU -> ru;
			case EN -> en;
			case JA -> ja;
			case ZH -> zh;
			case KO -> ko;
		};
	}

	public static String[] themeLabels(UiLanguage lang) {
		return switch (lang) {
			case RU -> new String[]{"Тёмная", "OLED", "Светлая"};
			case EN -> new String[]{"Dark", "OLED", "Light"};
			case JA -> new String[]{"ダーク", "OLED", "ライト"};
			case ZH -> new String[]{"深色", "OLED", "浅色"};
			case KO -> new String[]{"다크", "OLED", "라이트"};
		};
	}

	public static String[] candidateLayoutLabels(UiLanguage lang) {
		return switch (lang) {
			case RU -> new String[]{"Вертикальный", "Горизонтальный"};
			case EN -> new String[]{"Vertical", "Horizontal"};
			case JA -> new String[]{"縦並び", "横並び"};
			case ZH -> new String[]{"纵向", "横向"};
			case KO -> new String[]{"세로", "가로"};
		};
	}

	public static String[] memoryModeLabels(UiLanguage lang) {
		return switch (lang) {
			case RU -> new String[]{"Автовыгрузка", "Держать в ОЗУ"};
			case EN -> new String[]{"Auto-Unload", "Keep in RAM"};
			case JA -> new String[]{"メモリ解放", "RAMに保持"};
			case ZH -> new String[]{"关闭时释放", "常驻内存"};
			case KO -> new String[]{"메모리 해제", "RAM 유지"};
		};
	}

	public static String keyBindOpenMenu(UiLanguage lang) {
		return tr(
				lang,
				"Открыть меню IME Support",
				"Open IME Support Menu",
				"IME Supportメニューを開く",
				"打开 IME Support 菜单",
				"IME Support 메뉴 열기"
		);
	}

	public static String modDescription(UiLanguage lang) {
		return tr(
				lang,
				"Добавляет поддержку IME без Fabric API.",
				"Adds IME support without Fabric API.",
				"Fabric APIなしでIME入力サポートを追加します。",
				"无需 Fabric API 即可添加 IME 输入法支持。",
				"Fabric API 없이 IME 입력 지원을 추가합니다."
		);
	}

	public static String aboutFunFact(UiLanguage lang) {
		return tr(
				lang,
				"Забавный факт: мод вышел в день рождения автора.",
				"Fun fact: this mod was released on the author's birthday.",
				"豆知識：このModは作者の誕生日に公開されました。",
				"趣闻：本模组于作者生日当天发布。",
				"재미있는 사실: 이 모드는 제작자의 생일에 출시되었습니다."
		);
	}

	public static String aboutAuthorNote(UiLanguage lang) {
		return tr(
				lang,
				"Я старался над этим модом — если не нравится, переходите на моды от других авторов.",
				"I worked hard on this mod — if you don't like it, feel free to switch to mods by other authors.",
				"このModは頑張って作りました。気に入らない場合は他の作者のModをお使いください。",
				"这个模组是我用心制作的，如果不喜欢，欢迎改用其他作者的模组。",
				"이 모드를 열심히 만들었습니다. 마음에 들지 않으시면 다른 제작자의 모드를 이용해 주세요."
		);
	}

	public static String aboutMercyNote(UiLanguage lang) {
		return tr(
				lang,
				"Пощадите автора, если мод покажется плохим — он совсем не знает японский, китайский и корейский.",
				"Please go easy on the author if the mod feels rough — he doesn't know Japanese, Chinese, or Korean at all.",
				"もし出来が悪くても作者に優しくしてください。日本語・中国語・韓国語は全く分かりません。",
				"如果模组做得不够好，请对作者手下留情——作者完全不懂日语、中文和韩语。",
				"모드가 부족하더라도 제작자를 너그럽게 봐주세요. 일본어, 중국어, 한국어를 전혀 모릅니다."
		);
	}

	/**
	 * Shown at the bottom of the About tab whenever the active UI language is not Russian.
	 */
	public static String translationDisclaimer(UiLanguage lang) {
		return switch (lang) {
			case RU -> "";
			case EN -> "Sorry if any translation is inaccurate — I don't speak this language.";
			case JA -> "翻訳が不自然な場合は申し訳ありません。作者は日本語を話せません。";
			case ZH -> "如果翻译有不准确的地方，请多包涵——作者并不懂中文。";
			case KO -> "번역이 어색할 수 있는 점 양해 부탁드립니다. 제작자는 한국어를 하지 못합니다.";
		};
	}
}
