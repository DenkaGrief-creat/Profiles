"""Переносит код мода из папки 26.x (26.1–26.4) в папку 1.21.11.

Запуск из корня репозитория 1.21.11:
    python scripts/port-to-1.21.py          # 26.1 → 1.21.11
    python scripts/port-to-1.21.py 26.2     # 26.2 → 1.21.11
    python scripts/port-to-1.21.py 26.3     # 26.3 → 1.21.11
    python scripts/port-to-1.21.py 26.4     # 26.4 → 1.21.11

Скрипт — обратная версия scripts/port-to-26.1.py: копирует общие файлы
(они не зависят от версии игры) и переписывает официальные имена Minecraft
26.x обратно в Yarn-имена 1.21.11.
"""

import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
VERSIONS = ("26.1", "26.2", "26.3", "26.4")

SOURCE_JAVA = HERE / "src/main/java/pizza/cherry/prof"
TARGET_JAVA = HERE / "src/main/java/pizza/cherry/prof"
TARGET_MIXINS = TARGET_JAVA / "mixin"
TARGET_LANG = HERE / "src/main/resources/assets/cherryprof/lang"
TARGET_RESOURCES = HERE / "src/main/resources"

# Эти файлы одинаковые во всех версиях: только Java, без классов Minecraft,
# кроме FabricLoader, который называется одинаково.
SHARED = [
    "ArcRasterizer.java",
    "Cm2Api.java",
    "Cm2RankedStats.java",
    "ChatProfileClick.java",
    "LocalMatchStats.java",
    "PlayerExtra.java",
    "ProfileApi.java",
    "ProfileCache.java",
    "ProfileConfig.java",
    "ProfileData.java",
    "ProfileStore.java",
    "RankLadder.java",
    "RankedMatches.java",
    "TopApi.java",
]

# Эти файлы рисуют, регистрируют команды или читают чат — имена классов различаются.
RENAMED = [
    "Lang.java",
    "RankIcons.java",
    "NicknameSuggestions.java",
    "CherryProfileClient.java",
    "ProfileScreen.java",
    "RatingStatsScreen.java",
    "ProfileSettingsScreen.java",
    "CompareScreen.java",
    "ProfileStats.java",
    "TopScreen.java",
    "UpdateCheck.java",
]

MIXINS = [
    "ClientCommonNetworkHandlerMixin.java",
    "ClientPlayNetworkHandlerMixin.java",
]

REPLACEMENTS = [
    # Пакеты и классы.
    ("net.minecraft.network.chat.Component", "net.minecraft.text.Text"),
    ("net.minecraft.client.gui.GuiGraphicsExtractor", "net.minecraft.client.gui.DrawContext"),
    ("GuiGraphicsExtractor", "DrawContext"),
    ("net.minecraft.util.Mth", "net.minecraft.util.math.MathHelper"),
    ("net.minecraft.client.Minecraft", "net.minecraft.client.MinecraftClient"),
    ("net.minecraft.resources.Identifier", "net.minecraft.util.Identifier"),
    ("Identifier.fromNamespaceAndPath(", "Identifier.of("),
    ("net.minecraft.client.renderer.RenderPipelines", "net.minecraft.client.gl.RenderPipelines"),
    ("net.minecraft.client.renderer.texture.DynamicTexture",
     "net.minecraft.client.texture.NativeImageBackedTexture"),
    ("DynamicTexture", "NativeImageBackedTexture"),
    ("com.mojang.blaze3d.platform.NativeImage", "net.minecraft.client.texture.NativeImage"),
    ("net.minecraft.client.gui.screens.Screen", "net.minecraft.client.gui.screen.Screen"),
    ("net.minecraft.client.resources.sounds.SimpleSoundInstance",
     "net.minecraft.client.sound.PositionedSoundInstance"),
    ("SimpleSoundInstance", "PositionedSoundInstance"),
    ("net.minecraft.sounds.SoundEvents", "net.minecraft.sound.SoundEvents"),
    ("net.minecraft.client.input.MouseButtonEvent", "net.minecraft.client.gui.Click"),
    ("MouseButtonEvent", "Click"),
    ("net.minecraft.client.input.KeyEvent", "net.minecraft.client.input.KeyInput"),
    ("KeyEvent", "KeyInput"),
    ("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen",
     "net.minecraft.client.gui.screen.ingame.HandledScreen"),
    ("AbstractContainerScreen", "HandledScreen"),
    ("net.minecraft.client.gui.screens.dialog.DialogScreen",
     "net.minecraft.client.gui.screen.dialog.DialogScreen"),
    ("net.minecraft.server.dialog.body.PlainMessage",
     "net.minecraft.dialog.body.PlainMessageDialogBody"),
    ("net.minecraft.server.dialog.body.ItemBody",
     "net.minecraft.dialog.body.ItemDialogBody"),
    ("net.minecraft.server.dialog.body.DialogBody",
     "net.minecraft.dialog.body.DialogBody"),
    ("net.minecraft.server.dialog.Dialog", "net.minecraft.dialog.type.Dialog"),
    ("ItemBody", "ItemDialogBody"),
    ("var stack = itemBody.item().create();", "var stack = itemBody.item();"),
    ("net.minecraft.core.component.DataComponents", "net.minecraft.component.DataComponentTypes"),
    ("DataComponents", "DataComponentTypes"),
    ("net.minecraft.world.item.ItemStack", "net.minecraft.item.ItemStack"),
    # Методы и поля.
    ("Minecraft.getInstance().setScreen", "MinecraftClient.getInstance().setScreen"),
    ("Minecraft.getInstance().screen", "MinecraftClient.getInstance().screen"),
    (".getConnection()", ".getNetworkHandler()"),
    (".getCommands()", ".getCommandDispatcher()"),
    (".sendCommand(", ".sendChatCommand("),
    (".closeContainer()", ".closeHandledScreen()"),
    (".getMenu()", ".getScreenHandler()"),
    (".getItem()", ".getStack()"),
    ("stack.getHoverName()", "stack.getName()"),
    (".containerMenu", ".currentScreenHandler"),
    (".containerId", ".syncId"),
    (".getOnlinePlayers()", ".getPlayerList()"),
    (".addClientSystemMessage(", ".addMessage("),
    (".keyboardHandler.setClipboard(", ".keyboard.setClipboard("),
    (".getChat()", ".getChatHud()"),
    ("this.font", "this.textRenderer"),
    (".pose()", ".getMatrices()"),
    ("extractRenderState(", "render("),
    ("public void onClose()", "public void close()"),
    ("super.onClose()", "super.close()"),
    ("public void added()", "public void onDisplayed()"),
    ("super.added()", "super.onDisplayed()"),
    (".getPixels()", ".getImage()"),
    (".setPixel(", ".setColorArgb("),
    ("context.blit(", "context.drawTexture("),
    ("net.fabricmc.fabric.api.client.command.v2.ClientCommands",
     "net.fabricmc.fabric.api.client.command.v2.ClientCommandManager"),
    ("ClientCommands", "ClientCommandManager"),
]

# Одиночные слова: заменяем только целые имена, чтобы не портить комментарии.
WHOLE_WORDS = [
    ("Component", "Text"),
    ("Minecraft", "MinecraftClient"),
    ("Mth", "MathHelper"),
]

# Миксины: официальные имена 26.x обратно в Yarn 1.21.11.
MIXIN_REPLACEMENTS = [
    ("net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl",
     "net.minecraft.client.network.ClientCommonNetworkHandler"),
    ("net.minecraft.client.multiplayer.ClientPacketListener",
     "net.minecraft.client.network.ClientPlayNetworkHandler"),
    ("net.minecraft.client.gui.screens.Screen", "net.minecraft.client.gui.screen.Screen"),
    ("sendUnattendedCommand", "runClickEventCommand"),
    ("net.minecraft.network.protocol.common.ClientboundShowDialogPacket",
     "net.minecraft.network.packet.s2c.common.ShowDialogS2CPacket"),
    ("net.minecraft.network.protocol.common.ClientboundDisconnectPacket",
     "net.minecraft.network.packet.s2c.common.DisconnectS2CPacket"),
    ("net.minecraft.network.protocol.common.ClientboundTransferPacket",
     "net.minecraft.network.packet.s2c.common.ServerTransferS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundOpenScreenPacket",
     "net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket",
     "net.minecraft.network.packet.s2c.play.InventoryS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket",
     "net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundLoginPacket",
     "net.minecraft.network.packet.s2c.play.GameJoinS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundTabListPacket",
     "net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket"),
    ("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket",
     "net.minecraft.network.packet.s2c.play.PlayerListS2CPacket"),
    ("net.minecraft.network.chat.Component", "net.minecraft.text.Text"),
    ("ClientboundShowDialogPacket", "ShowDialogS2CPacket"),
    ("ClientboundDisconnectPacket", "DisconnectS2CPacket"),
    ("ClientboundTransferPacket", "ServerTransferS2CPacket"),
    ("ClientboundOpenScreenPacket", "OpenScreenS2CPacket"),
    ("ClientboundContainerSetContentPacket", "InventoryS2CPacket"),
    ("ClientboundContainerSetSlotPacket", "ScreenHandlerSlotUpdateS2CPacket"),
    ("ClientboundLoginPacket", "GameJoinS2CPacket"),
    ("ClientboundTabListPacket", "PlayerListHeaderS2CPacket"),
    ("ClientboundPlayerInfoUpdatePacket", "PlayerListS2CPacket"),
    ("handleShowDialog", "onShowDialog"),
    ("handleOpenScreen", "onOpenScreen"),
    ("handleContainerContent", "onInventory"),
    ("handleContainerSetSlot", "onScreenHandlerSlotUpdate"),
    ("handleDisconnect", "onDisconnect"),
    ("handleTransfer", "onServerTransfer"),
    ("handleLogin", "onGameJoin"),
    ("handleTabListCustomisation", "onPlayerListHeader"),
    ("handlePlayerInfoUpdate", "onPlayerList"),
    ("packet.getContainerId()", "packet.getSyncId()"),
    ("packet.containerId()", "packet.syncId()"),
    ("packet.items()", "packet.contents()"),
    ("packet.getTitle()", "packet.getName()"),
    ("packet.getItem()", "packet.getStack()"),
    ("packet.entries()", "packet.getEntries()"),
]


def version_number(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def convert_mixin(text: str, version: str = "26.1") -> str:
    for old, new in MIXIN_REPLACEMENTS:
        text = text.replace(old, new)
    text = re.sub(r"\bComponent\b", "Text", text)
    text = re.sub(r"\bMinecraft\b", "MinecraftClient", text)
    return text


def reverse_profile_stats_26_4(text: str) -> str:
    old = (
        "\t\tCommandNode<?> root = null;\n"
        "\t\tSuggestionBox suggestions = handler.commandSuggestions();\n"
        "\t\tif (suggestions != null) {\n"
        "\t\t\ttry {\n"
        "\t\t\t\tSuggestionContext context = handler.getSuggestionsProvider();\n"
        "\t\t\t\tif (context != null) {\n"
        "\t\t\t\t\troot = suggestions.parse(\"\", context).parseResults().getContext().getRootNode();\n"
        "\t\t\t\t}\n"
        "\t\t\t} catch (RuntimeException e) {\n"
        "\t\t\t\troot = null;\n"
        "\t\t\t}\n"
        "\t\t}\n"
        "\t\tif (root == null || root.getChild(\"stats\") == null) {"
    )
    new = (
        "\t\tvar dispatcher = handler.getCommands();\n"
        "\t\tif (dispatcher == null || dispatcher.getRoot().getChild(\"stats\") == null) {"
    )
    if old not in text:
        return text
    text = text.replace(old, new)
    for line in (
        "import com.mojang.brigadier.tree.CommandNode;\n",
        "import net.minecraft.commands.SuggestionBox;\n",
        "import net.minecraft.commands.suggestions.SuggestionContext;\n",
    ):
        text = text.replace(line, "")
    return text


def reverse_nickname_suggestions_26_4(text: str) -> str:
    text = text.replace(
        "\t\tCommandNode<?> root = rootCommandNode(client);\n"
        "\t\tCommandNode<?> compare = root == null ? null : root.getChild(\"compare\");\n",
        "\t\tCommandNode<?> compare = client.getConnection().getCommands().getRoot().getChild(\"compare\");\n",
    )
    text = re.sub(
        r"\n\n\tprivate static CommandNode<\?> rootCommandNode\(Minecraft client\) \{.*?\n\t\}\n\n",
        "\n\n",
        text,
        flags=re.S,
    )
    for line in (
        "import net.minecraft.commands.SuggestionBox;\n",
        "import net.minecraft.commands.suggestions.SuggestionContext;\n",
    ):
        text = text.replace(line, "")
    return text


def reverse_profile_screen_26_4(text: str) -> str:
    # Убираем хелперы работы с внешними текстурами.
    text = re.sub(
        r"\n\tprivate static TextureResources registerTexture\(Identifier id, String name, NativeImage image\) \{.*?\n\t\}\n\n",
        "\n",
        text,
        flags=re.S,
    )
    text = re.sub(
        r"\n\tprivate static void releaseTexture\(Identifier id, TextureResources resources\) \{.*?\n\t\}\n\n",
        "\n",
        text,
        flags=re.S,
    )
    # Импорты и поля.
    text = text.replace(
        "import com.mojang.blaze3d.systems.RenderSystem;\n"
        "import net.minecraft.client.renderer.texture.ExternalTextureProvider;\n"
        "import net.minecraft.client.renderer.texture.TextureResources;\n",
        "import net.minecraft.client.renderer.texture.DynamicTexture;\n",
    )
    text = text.replace(
        "\tprivate TextureResources arcTexture;\n\tprivate NativeImage arcImage;\n",
        "\tprivate DynamicTexture arcTexture;\n",
    )
    for kind in ("avatar", "background", "frame", "flag"):
        text = re.sub(rf"\tprivate TextureResources {kind}Texture;\n", "", text)

    # Освобождение дуги и её картинки при закрытии окна.
    text = re.sub(
        r"\t\tif \(this\.arcId != null\) \{\n"
        r"\t\t\treleaseTexture\(this\.arcId, this\.arcTexture\);\n"
        r"\t\t\tthis\.arcId = null;\n"
        r"\t\t\tthis\.arcTexture = null;\n"
        r"\t\t\}\n",
        "",
        text,
    )
    text = re.sub(
        r"\t\tif \(this\.arcImage != null\) \{\n"
        r"\t\t\tthis\.arcImage\.close\(\);\n"
        r"\t\t\tthis\.arcImage = null;\n"
        r"\t\t\}\n",
        "",
        text,
    )

    # releaseTexture(...) обратно в release(...) и убираем лишние обнуления.
    text = re.sub(
        r"releaseTexture\(this\.(\w+)Id, this\.\1Texture\);",
        lambda m: f"Minecraft.getInstance().getTextureManager().release(this.{m.group(1)}Id);",
        text,
    )
    text = re.sub(r"[ \t]*this\.(?:avatar|background|frame|flag)Texture = null;\n", "", text)

    def revert_sized(m: re.Match) -> str:
        indent = m.group("indent")
        kind = m.group("kind")
        return (
            f"{indent}Minecraft.getInstance().getTextureManager()\n"
            f"{indent}\t\t.register(id, new DynamicTexture(() -> \"cherryprof-{kind}\", image));\n"
            f"{indent}this.{kind}Width = image.getWidth();\n"
            f"{indent}this.{kind}Height = image.getHeight();\n"
            f"{indent}this.{kind}Id = id;"
        )

    text = re.sub(
        r"(?P<indent>[ \t]*)int width = image\.getWidth\(\);\n"
        r"[ \t]*int height = image\.getHeight\(\);\n"
        r"[ \t]*TextureResources texture;\n"
        r"[ \t]*try \{\n"
        r"[ \t]*texture = registerTexture\(id, \"cherryprof-(?P<kind>background|frame|flag)\", image\);\n"
        r"[ \t]*\} finally \{\n"
        r"[ \t]*image\.close\(\);\n"
        r"[ \t]*\}\n"
        r"[ \t]*this\.(?P=kind)Width = width;\n"
        r"[ \t]*this\.(?P=kind)Height = height;\n"
        r"[ \t]*this\.(?P=kind)Id = id;\n"
        r"[ \t]*this\.(?P=kind)Texture = texture;",
        revert_sized,
        text,
    )
    text = re.sub(
        r"(?P<indent>[ \t]*)TextureResources texture;\n"
        r"[ \t]*try \{\n"
        r"[ \t]*texture = registerTexture\(id, \"cherryprof-avatar\", image\);\n"
        r"[ \t]*\} finally \{\n"
        r"[ \t]*image\.close\(\);\n"
        r"[ \t]*\}\n",
        lambda m: (
            f"{m.group('indent')}Minecraft.getInstance().getTextureManager()\n"
            f"{m.group('indent')}\t\t.register(id, new DynamicTexture(() -> \"cherryprof-avatar\", image));\n"
        ),
        text,
    )
    text = text.replace(
        "\t\t\tthis.avatarId = id;\n\t\t\tthis.avatarTexture = texture;\n",
        "\t\t\tthis.avatarId = id;\n",
    )
    # Текстура дуги.
    text = text.replace(
        "\t\t\tTextureResources texture = registerTexture(id, \"cherryprof-arc\", image);\n"
        "\t\t\tthis.arcId = id;\n"
        "\t\t\tthis.arcTexture = texture;\n"
        "\t\t\tthis.arcImage = image;\n",
        "\t\t\tDynamicTexture texture = new DynamicTexture(() -> \"cherryprof-arc\", image);\n"
        "\t\t\tMinecraft.getInstance().getTextureManager().register(id, texture);\n"
        "\t\t\tthis.arcId = id;\n"
        "\t\t\tthis.arcTexture = texture;\n",
    )
    text = text.replace(
        "\t\t\tNativeImage pixels = this.arcImage;\n",
        "\t\t\tNativeImage pixels = this.arcTexture.getPixels();\n",
    )
    text = text.replace(
        "\t\t\tpixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(),\n"
        "\t\t\t\t\tthis.arcTexture.texture());\n",
        "\t\t\tthis.arcTexture.upload();\n",
    )
    return text


def reverse_26_4(text: str, filename: str) -> str:
    if filename == "ProfileScreen.java":
        text = reverse_profile_screen_26_4(text)
    elif filename == "ProfileStats.java":
        text = reverse_profile_stats_26_4(text)
    elif filename == "NicknameSuggestions.java":
        text = reverse_nickname_suggestions_26_4(text)

    text = text.replace(
        "public void extractRenderState(GuiGraphicsExtractor context) {",
        "public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {",
    )
    text = re.sub(
        r"\n\t\tint mouseX = context\.mouseX\(\);\n\t\tint mouseY = context\.mouseY\(\);",
        "",
        text,
    )
    text = text.replace(
        "import net.minecraft.client.gui.GuiPipeline;",
        "import net.minecraft.client.renderer.RenderPipelines;",
    )
    text = text.replace("GuiPipeline.TEXTURED", "RenderPipelines.GUI_TEXTURED")
    text = text.replace("Math.clamp(", "Mth.clamp(")
    text = text.replace(
        "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F, 1.0F)",
        "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)",
    )
    return text


def reverse_26_3(text: str) -> str:
    text = text.replace(
        "import com.mojang.blaze3d.platform.InputConstants;",
        "import org.lwjgl.glfw.GLFW;",
    )
    text = re.sub(r"\bInputConstants\.KEY_([A-Z0-9]+)\b", r"GLFW.GLFW_KEY_\1", text)
    return text


def reverse_26_2(text: str) -> str:
    text = text.replace("Minecraft.getInstance().gui.setScreen", "Minecraft.getInstance().setScreen")
    text = re.sub(r"\bclient\.gui\.setScreen\b", "client.setScreen", text)
    text = text.replace("Minecraft.getInstance().gui.screen()", "Minecraft.getInstance().screen")
    text = re.sub(r"\bclient\.gui\.screen\(\)", "client.screen", text)
    text = text.replace(".gui.hud.getChat()", ".gui.getChat()")
    return text


def convert(text: str, version: str = "26.1", filename: str = "") -> str:
    number = version_number(version)
    if number >= (26, 4):
        text = reverse_26_4(text, filename)
    if number >= (26, 3):
        text = reverse_26_3(text)
    if number >= (26, 2):
        text = reverse_26_2(text)

    # Текст: в 26.x он рисуется через context.text(font, ...), в 1.21.11 — через
    # drawTextWithShadow. Делаем это до замены this.font.
    text = re.sub(r"context\.text\(this\.font, text, 0, 0, (.*?), true\);",
                  r"context.drawTextWithShadow(this.textRenderer, text, 0, 0, \1);", text)

    for old, new in REPLACEMENTS:
        text = text.replace(old, new)

    # Одиночные PlainMessage(...) (после замены пакета уже не трогаем PlainMessageDialogBody).
    text = re.sub(r"\bPlainMessage\b(?!DialogBody)", "PlainMessageDialogBody", text)

    # client.gui.* → client.inGameHud.*, не задевая пакеты net.minecraft.client.gui.*.
    text = re.sub(r"(?<![\w.])(client|this\.client)\.gui\.", r"\1.inGameHud.", text)
    text = text.replace("Minecraft.getInstance().gui.", "Minecraft.getInstance().inGameHud.")

    for old, new in WHOLE_WORDS:
        text = re.sub(rf"\b{old}\b", new, text)

    # Текстуры: release(...) -> destroyTexture(...), register(...) -> registerTexture(...).
    text = re.sub(r"\.getTextureManager\(\)\s*\.release\(",
                  ".getTextureManager().destroyTexture(", text)
    text = re.sub(r"(getTextureManager\(\)\s*)\.register\(", r"\1.registerTexture(", text)

    # .screen → .currentScreen только у клиента, чтобы не задеть .screens в пакетах.
    text = re.sub(r"((?:MinecraftClient)\.getInstance\(\)|client)\.screen\b",
                  r"\1.currentScreen", text)

    # Ширина текста в 1.21.11 — getWidth (у картинки она и так getWidth).
    text = text.replace(".width(", ".getWidth(")

    # Звук кнопки.
    text = text.replace("PositionedSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)",
                        "PositionedSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F)")

    # Шрифт в 1.21.11 — TextRenderer из поля Screen.
    text = text.replace("import net.minecraft.client.gui.Font;\n", "")
    text = text.replace("Font renderer = this.textRenderer;", "TextRenderer renderer = this.textRenderer;")
    if "TextRenderer renderer" in text and "import net.minecraft.client.font.TextRenderer;" not in text:
        text = text.replace("import net.minecraft.client.MinecraftClient;",
                            "import net.minecraft.client.MinecraftClient;\n"
                            "import net.minecraft.client.font.TextRenderer;", 1)

    return text


def parse_version(argv: list[str]) -> str:
    version = argv[0] if argv else "26.1"
    if version not in VERSIONS:
        raise SystemExit(f"Неизвестная версия {version}. Доступны: {', '.join(VERSIONS)}.")
    return version


def main() -> None:
    version = parse_version(sys.argv[1:])
    source = HERE.parent / f"Profiles-{version}"
    if not source.exists():
        raise SystemExit(f"Нет папки {source}. Скрипт ждёт рядом папку Profiles-{version}.")

    source_java = source / "src/main/java/pizza/cherry/prof"
    source_mixins = source_java / "mixin"
    source_lang = source / "src/main/resources/assets/cherryprof/lang"
    source_resources = source / "src/main/resources"

    for name in SHARED:
        shutil.copy2(source_java / name, TARGET_JAVA / name)
        print("копия      ", name)

    TARGET_LANG.mkdir(parents=True, exist_ok=True)
    for path in source_lang.glob("*.json"):
        shutil.copy2(path, TARGET_LANG / path.name)
        print("копия языка", path.name)

    rank_source = source_resources / "assets/cherryprof/textures/gui/ranks"
    rank_target = TARGET_RESOURCES / "assets/cherryprof/textures/gui/ranks"
    if rank_source.exists():
        rank_target.mkdir(parents=True, exist_ok=True)
        icons = list(rank_source.glob("*.png"))
        for path in icons:
            shutil.copy2(path, rank_target / path.name)
        print("копия значков рангов", len(icons))

    for name in RENAMED:
        text = (source_java / name).read_text(encoding="utf-8")
        (TARGET_JAVA / name).write_text(convert(text, version, name), encoding="utf-8", newline="\r\n")
        print("перенос    ", name)

    TARGET_MIXINS.mkdir(parents=True, exist_ok=True)
    for name in MIXINS:
        text = (source_mixins / name).read_text(encoding="utf-8")
        (TARGET_MIXINS / name).write_text(convert_mixin(text, version), encoding="utf-8", newline="\r\n")
        print("миксин     ", name)

    print(f"Готово ({version}). Соберите 1.21.11: ./gradlew build")


if __name__ == "__main__":
    main()
