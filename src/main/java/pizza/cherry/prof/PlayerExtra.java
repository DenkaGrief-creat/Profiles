package pizza.cherry.prof;

import java.util.Locale;

/**
 * Дополнительные данные профиля с cm2news.xyz: клан, роль в клане, страна,
 * а также кастомный фон карточки и рамка аватара (если игрок их купил).
 * Любое поле может быть null — сайт не у всех игроков их заполняет.
 */
public record PlayerExtra(
		String clanName,
		String clanRole,
		String country,
		String role,
		String avatarFrameUrl,
		String backgroundUrl,
		String backgroundPosterUrl,
		String backgroundKind,
		Integer backgroundDim,
		Boolean backgroundGlass,
		Float backgroundGlassBlur,
		Integer backgroundGlassOpacity
) {
	public boolean hasClan() {
		return clanName != null && !clanName.isBlank();
	}

	public boolean hasCountry() {
		return country != null && !country.isBlank();
	}

	/** Код страны в верхнем регистре, например "RU". */
	public String countryCode() {
		return hasCountry() ? country.trim().toUpperCase(Locale.ROOT) : null;
	}

	/** "Fear · Основа", либо "без клана". */
	public String clanText() {
		if (!hasClan()) {
			return "без клана";
		}
		if (clanRole == null || clanRole.isBlank()) {
			return clanName;
		}
		return clanName + " · " + clanRole;
	}

	public boolean hasFrame() {
		return avatarFrameUrl != null && !avatarFrameUrl.isBlank();
	}

	public boolean hasBackground() {
		return backgroundUrl != null && !backgroundUrl.isBlank();
	}

	public boolean hasBackgroundPoster() {
		return backgroundPosterUrl != null && !backgroundPosterUrl.isBlank();
	}
}
