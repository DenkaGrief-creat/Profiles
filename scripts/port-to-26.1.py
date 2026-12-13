"""Переносит код мода из папки 1.21.11 в папку 26.1.

Запуск из корня репозитория 1.21.11:
    python scripts/port-to-26.1.py

Скрипт копирует общие файлы (они не зависят от версии игры) и переписывает
имена классов Minecraft: в 1.21.11 разметка Yarn, в 26.1 — официальная.
После запуска соберите обе версии.
"""

import re
import shutil
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
TARGET = HERE.parent / "cherry-prof-26.1"

SOURCE_JAVA = HERE / "src/main/java/pizza/cherry/prof"
TARGET_JAVA = TARGET / "src/main/java/pizza/cherry/prof"
SOURCE_LANG = HERE / "src/main/resources/assets/cherryprof/lang"
TARGET_LANG = TARGET / "src/main/resources/assets/cherryprof/lang"

# Эти файлы одинаковые в обеих версиях: только Java, без классов Minecraft,
# кроме FabricLoader, который называется одинаково.
SHARED = ["ProfileData.java", "ProfileApi.java", "ProfileCache.java", "ProfileConfig.java"]

# Эти файлы рисуют или регистрируют команды, поэтому имена классов различаются.
RENAMED = [
    "Lang.java",
    "CherryProfileClient.java",
    "ProfileScreen.java",
    "ProfileSettingsScreen.java",
    "CompareScreen.java",
    "ProfileStats.java",
]

REPLACEMENTS = [
    # Пакеты и классы.
    ("net.minecraft.text.Text", "net.minecraft.network.chat.Component"),
    ("Text.translatable", "Component.translatable"),
    ("Text.literal", "Component.literal"),
    ("net.minecraft.client.gui.DrawContext", "net.minecraft.client.gui.GuiGraphicsExtractor"),
    ("net.minecraft.util.math.MathHelper", "net.minecraft.util.Mth"),
    ("net.minecraft.client.MinecraftClient", "net.minecraft.client.Minecraft"),
    ("MinecraftClient", "Minecraft"),
    ("MathHelper", "Mth"),
    ("DrawContext", "GuiGraphicsExtractor"),
    ("net.minecraft.util.Identifier", "net.minecraft.resources.Identifier"),
    ("Identifier.of(", "Identifier.fromNamespaceAndPath("),
    ("net.minecraft.client.gl.RenderPipelines", "net.minecraft.client.renderer.RenderPipelines"),
    ("net.minecraft.client.texture.NativeImageBackedTexture",
     "net.minecraft.client.renderer.texture.DynamicTexture"),
    ("NativeImageBackedTexture", "DynamicTexture"),
    ("net.minecraft.client.texture.NativeImage", "com.mojang.blaze3d.platform.NativeImage"),
    ("net.minecraft.client.gui.screen.Screen", "net.minecraft.client.gui.screens.Screen"),
    ("net.minecraft.client.sound.PositionedSoundInstance",
     "net.minecraft.client.resources.sounds.SimpleSoundInstance"),
    ("PositionedSoundInstance", "SimpleSoundInstance"),
    ("net.minecraft.sound.SoundEvents", "net.minecraft.sounds.SoundEvents"),
    ("net.minecraft.client.gui.Click", "net.minecraft.client.input.MouseButtonEvent"),
    ("net.minecraft.client.gui.DrawContext", "net.minecraft.client.gui.GuiGraphicsExtractor"),
    ("net.minecraft.client.gui.screen.ingame.HandledScreen",
     "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen"),
    ("net.minecraft.component.DataComponentTypes", "net.minecraft.core.component.DataComponents"),
    ("HandledScreen", "AbstractContainerScreen"),
    ("DataComponentTypes", "DataComponents"),
    # Методы и поля.
    ("Text message", "Component message"),
    ("Click click", "MouseButtonEvent click"),
    (".getNetworkHandler()", ".getConnection()"),
    (".getCommandDispatcher()", ".getCommands()"),
    (".sendChatCommand(", ".sendCommand("),
    (".getScreenHandler()", ".getMenu()"),
    (".getStack()", ".getItem()"),
    ("stack.getName()", "stack.getHoverName()"),
    ("drawTexture(", "blit("),
    ("this.textRenderer", "this.font"),
    ("this.client.setScreen", "Minecraft.getInstance().setScreen"),
    (".currentScreen", ".screen"),
    ("getMatrices()", "pose()"),
    ("drawTexture", "blit"),
    ("destroyTexture", "release"),
    ("registerTexture", "register"),
    ("public void render(GuiGraphicsExtractor context", "public void extractRenderState(GuiGraphicsExtractor context"),
    ("public void close()", "public void onClose()"),
    ("super.close()", "super.onClose()"),
    ("net.fabricmc.fabric.api.client.command.v2.ClientCommandManager",
     "net.fabricmc.fabric.api.client.command.v2.ClientCommands"),
    ("ClientCommandManager", "ClientCommands"),
]


def convert(text: str) -> str:
    for old, new in REPLACEMENTS:
        text = text.replace(old, new)

    # Текст в 26.1 рисуется через context.text(font, ...).
    text = re.sub(r"context\.drawTextWithShadow\(this\.font, text, 0, 0, withAlpha\(([^;]+)\)\);",
                  r"context.text(this.font, text, 0, 0, withAlpha(\1), true);", text)
    text = re.sub(r"context\.drawTextWithShadow\(this\.font, text, 0, 0, ([^;]+)\);",
                  r"context.text(this.font, text, 0, 0, \1, true);", text)

    # Ширина текста в 26.1 — font.width, у картинки остаётся getWidth.
    text = text.replace(".getWidth(", ".width(")
    text = text.replace("image.width()", "image.getWidth()")

    # Звук кнопки.
    text = text.replace("SimpleSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F)",
                        "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)")

    # Шрифт берётся из поля Screen (font), отдельный импорт не нужен.
    text = text.replace("import net.minecraft.client.font.TextRenderer;\n", "")
    text = text.replace("TextRenderer renderer = this.font;", "Font renderer = this.font;")
    if "Font renderer" in text and "import net.minecraft.client.gui.Font;" not in text:
        text = text.replace("import net.minecraft.client.Minecraft;",
                            "import net.minecraft.client.Minecraft;\nimport net.minecraft.client.gui.Font;", 1)

    return text


def main() -> None:
    if not TARGET.exists():
        raise SystemExit(f"Нет папки {TARGET}. Скрипт ждёт рядом папку cherry-prof-26.1.")

    for name in SHARED:
        shutil.copy2(SOURCE_JAVA / name, TARGET_JAVA / name)
        print("копия      ", name)

    TARGET_LANG.mkdir(parents=True, exist_ok=True)
    for path in SOURCE_LANG.glob("*.json"):
        shutil.copy2(path, TARGET_LANG / path.name)
        print("копия языка", path.name)

    for name in RENAMED:
        text = (SOURCE_JAVA / name).read_text(encoding="utf-8")
        (TARGET_JAVA / name).write_text(convert(text), encoding="utf-8", newline="\r\n")
        print("перенос    ", name)

    print("Готово. Соберите обе версии: ./gradlew build в обеих папках.")


if __name__ == "__main__":
    main()
