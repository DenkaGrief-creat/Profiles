package pizza.cherry.prof;

import java.util.Locale;

/**
 * Дополнительные данные профиля с cm2news.xyz: клан, роль в клане и страна.
 * Любое поле может быть null — сайт не у всех игроков их заполняет.
 */
public record PlayerExtra(String clanName, String clanRole, String country, String role) {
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
}
