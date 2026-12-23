"""Переносит код мода из папки 1.21.11 в папку 26.x (26.1–26.4).

Запуск из корня репозитория 1.21.11:
    python scripts/port-to-26.1.py          # 1.21.11 → 26.1
    python scripts/port-to-26.1.py 26.2     # 1.21.11 → 26.2
    python scripts/port-to-26.1.py 26.3     # 1.21.11 → 26.3
    python scripts/port-to-26.1.py 26.4     # 1.21.11 → 26.4

Скрипт копирует общие файлы (они не зависят от версии игры) и переписывает
имена классов Minecraft: в 1.21.11 разметка Yarn, в 26.x — официальная.
После запуска соберите обе версии.
"""

import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
VERSIONS = ("26.1", "26.2", "26.3", "26.4")

SOURCE_JAVA = HERE / "src/main/java/pizza/cherry/prof"
SOURCE_MIXINS = SOURCE_JAVA / "mixin"
SOURCE_LANG = HERE / "src/main/resources/assets/cherryprof/lang"
SOURCE_RESOURCES = HERE / "src/main/resources"

# Миксины используют имена классов и методов, которые в версиях различаются.
MIXINS = [
    "ClientCommonNetworkHandlerMixin.java",
    "ClientPlayNetworkHandlerMixin.java",
]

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

# Эти файлы рисуют или регистрируют команды, поэтому имена классов различаются.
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
    ("net.minecraft.client.gui.screen.ingame.HandledScreen",
     "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen"),
    ("net.minecraft.client.gui.screen.dialog.DialogScreen",
     "net.minecraft.client.gui.screens.dialog.DialogScreen"),
    ("net.minecraft.dialog.body.PlainMessageDialogBody", "net.minecraft.server.dialog.body.PlainMessage"),
    ("net.minecraft.dialog.body.ItemDialogBody", "net.minecraft.server.dialog.body.ItemBody"),
    ("net.minecraft.dialog.body.DialogBody", "net.minecraft.server.dialog.body.DialogBody"),
    ("net.minecraft.dialog.type.Dialog", "net.minecraft.server.dialog.Dialog"),
    ("PlainMessageDialogBody", "PlainMessage"),
    ("ItemDialogBody", "ItemBody"),
    ("var stack = itemBody.item();", "var stack = itemBody.item().create();"),
    ("net.minecraft.component.DataComponentTypes", "net.minecraft.core.component.DataComponents"),
    # Раньше общей замены HandledScreen, иначе выйдет closeAbstractContainerScreen.
    (".closeHandledScreen()", ".closeContainer()"),
    ("HandledScreen", "AbstractContainerScreen"),
    ("DataComponentTypes", "DataComponents"),
    # Методы и поля.
    ("Text message", "Component message"),
    ("Text text", "Component text"),
    ("net.minecraft.item.ItemStack", "net.minecraft.world.item.ItemStack"),
    ("Click click", "MouseButtonEvent click"),
    ("net.minecraft.client.input.KeyInput", "net.minecraft.client.input.KeyEvent"),
    ("KeyInput", "KeyEvent"),
    (".inGameHud", ".gui"),
    (".getChatHud()", ".getChat()"),
    (".addMessage(", ".addClientSystemMessage("),
    (".getPlayerList()", ".getOnlinePlayers()"),
    (".keyboard.setClipboard(", ".keyboardHandler.setClipboard("),
    (".getNetworkHandler()", ".getConnection()"),
    (".getCommandDispatcher()", ".getCommands()"),
    (".sendChatCommand(", ".sendCommand("),
    (".getScreenHandler()", ".getMenu()"),
    (".getStack()", ".getItem()"),
    ("stack.getName()", "stack.getHoverName()"),
    ("drawTexture(", "blit("),
    ("this.textRenderer", "this.font"),
    ("this.client.setScreen", "Minecraft.getInstance().setScreen"),
    # Сначала длинное имя: иначе .currentScreen съест его начало.
    ("currentScreenHandler", "containerMenu"),
    (".currentScreen", ".screen"),
    ("getMatrices()", "pose()"),
    ("destroyTexture", "release"),
    ("registerTexture", "register"),
    ("public void render(GuiGraphicsExtractor context", "public void extractRenderState(GuiGraphicsExtractor context"),
    ("public void onDisplayed()", "public void added()"),
    ("super.onDisplayed()", "super.added()"),
    ("this.arcTexture.getImage()", "this.arcTexture.getPixels()"),
    ("setColorArgb(", "setPixel("),
    ("public void close()", "public void onClose()"),
    ("super.close()", "super.onClose()"),
    ("net.fabricmc.fabric.api.client.command.v2.ClientCommandManager",
     "net.fabricmc.fabric.api.client.command.v2.ClientCommands"),
    ("ClientCommandManager", "ClientCommands"),
    # Скрытое серверное окно: обработчик и его закрытие.
    (".syncId", ".containerId"),
]

# Миксины: в 1.21.11 — Yarn, в 26.x — официальные имена и пакеты.
MIXIN_REPLACEMENTS = [
    ("net.minecraft.client.network.ClientCommonNetworkHandler",
     "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl"),
    ("net.minecraft.client.network.ClientPlayNetworkHandler",
     "net.minecraft.client.multiplayer.ClientPacketListener"),
    ("net.minecraft.client.gui.screen.Screen",
     "net.minecraft.client.gui.screens.Screen"),
    ("runClickEventCommand", "sendUnattendedCommand"),
    ("net.minecraft.network.packet.s2c.common.ShowDialogS2CPacket",
     "net.minecraft.network.protocol.common.ClientboundShowDialogPacket"),
    ("net.minecraft.network.packet.s2c.common.DisconnectS2CPacket",
     "net.minecraft.network.protocol.common.ClientboundDisconnectPacket"),
    ("net.minecraft.network.packet.s2c.common.ServerTransferS2CPacket",
     "net.minecraft.network.protocol.common.ClientboundTransferPacket"),
    ("net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundOpenScreenPacket"),
    ("net.minecraft.network.packet.s2c.play.InventoryS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket"),
    ("net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket"),
    ("net.minecraft.network.packet.s2c.play.GameJoinS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundLoginPacket"),
    ("net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundTabListPacket"),
    ("net.minecraft.network.packet.s2c.play.PlayerListS2CPacket",
     "net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket"),
    ("net.minecraft.text.Text", "net.minecraft.network.chat.Component"),
    ("ShowDialogS2CPacket", "ClientboundShowDialogPacket"),
    ("DisconnectS2CPacket", "ClientboundDisconnectPacket"),
    ("ServerTransferS2CPacket", "ClientboundTransferPacket"),
    ("OpenScreenS2CPacket", "ClientboundOpenScreenPacket"),
    ("InventoryS2CPacket", "ClientboundContainerSetContentPacket"),
    ("ScreenHandlerSlotUpdateS2CPacket", "ClientboundContainerSetSlotPacket"),
    ("GameJoinS2CPacket", "ClientboundLoginPacket"),
    ("PlayerListHeaderS2CPacket", "ClientboundTabListPacket"),
    ("PlayerListS2CPacket", "ClientboundPlayerInfoUpdatePacket"),
    ("onShowDialog", "handleShowDialog"),
    ("onOpenScreen", "handleOpenScreen"),
    ("onInventory", "handleContainerContent"),
    ("onScreenHandlerSlotUpdate", "handleContainerSetSlot"),
    ("onDisconnect", "handleDisconnect"),
    ("onServerTransfer", "handleTransfer"),
    ("onGameJoin", "handleLogin"),
    ("onPlayerListHeader", "handleTabListCustomisation"),
    ("onPlayerList", "handlePlayerInfoUpdate"),
    ("packet.getSyncId()", "packet.getContainerId()"),
    ("packet.syncId()", "packet.containerId()"),
    ("packet.contents()", "packet.items()"),
    ("packet.getName()", "packet.getTitle()"),
    ("packet.getStack()", "packet.getItem()"),
    ("packet.getEntries()", "packet.entries()"),
]


def version_number(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def convert_mixin(text: str, version: str = "26.1") -> str:
    for old, new in MIXIN_REPLACEMENTS:
        text = text.replace(old, new)
    text = re.sub(r"\bMinecraftClient\b", "Minecraft", text)
    text = re.sub(r"\bText\b", "Component", text)
    return text


def convert_26_2(text: str) -> str:
    text = text.replace("Minecraft.getInstance().setScreen", "Minecraft.getInstance().gui.setScreen")
    text = re.sub(r"\bclient\.setScreen\b", "client.gui.setScreen", text)
    text = text.replace("Minecraft.getInstance().screen", "Minecraft.getInstance().gui.screen()")
    text = re.sub(r"\bclient\.screen\b(?!\()", "client.gui.screen()", text)
    text = text.replace(".gui.getChat()", ".gui.hud.getChat()")
    return text


def convert_26_3(text: str) -> str:
    text = text.replace("import org.lwjgl.glfw.GLFW;",
                        "import com.mojang.blaze3d.platform.InputConstants;")
    text = re.sub(r"\bGLFW\.GLFW_KEY_([A-Z0-9]+)\b", r"InputConstants.KEY_\1", text)
    return text


def extract_method_body(text: str, signature: str) -> str | None:
    start = text.find(signature)
    if start < 0:
        return None
    start += len(signature)
    depth = 1
    index = start
    while index < len(text) and depth > 0:
        char = text[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
        index += 1
    return text[start:index]


def convert_profile_stats_26_4(text: str) -> str:
    old = (
        "\t\tvar dispatcher = handler.getCommands();\n"
        "\t\tif (dispatcher == null || dispatcher.getRoot().getChild(\"stats\") == null) {"
    )
    new = (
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
    if old not in text:
        return text
    text = text.replace(old, new)
    if "import com.mojang.brigadier.tree.CommandNode;" not in text:
        text = text.replace("import com.google.gson.JsonParser;\n",
                            "import com.google.gson.JsonParser;\n"
                            "import com.mojang.brigadier.tree.CommandNode;\n", 1)
    if "import net.minecraft.commands.SuggestionBox;" not in text:
        text = text.replace("import net.minecraft.client.Minecraft;\n",
                            "import net.minecraft.client.Minecraft;\n"
                            "import net.minecraft.commands.SuggestionBox;\n"
                            "import net.minecraft.commands.suggestions.SuggestionContext;\n", 1)
    return text


def convert_nickname_suggestions_26_4(text: str) -> str:
    old = "\t\tCommandNode<?> compare = client.getConnection().getCommands().getRoot().getChild(\"compare\");"
    new = (
        "\t\tCommandNode<?> root = rootCommandNode(client);\n"
        "\t\tCommandNode<?> compare = root == null ? null : root.getChild(\"compare\");"
    )
    if old not in text:
        return text
    text = text.replace(old, new)
    helper = (
        "\tprivate static CommandNode<?> rootCommandNode(Minecraft client) {\n"
        "\t\tSuggestionBox suggestions = client.getConnection().commandSuggestions();\n"
        "\t\tif (suggestions == null) {\n"
        "\t\t\treturn null;\n"
        "\t\t}\n"
        "\t\ttry {\n"
        "\t\t\tSuggestionContext context = client.getConnection().getSuggestionsProvider();\n"
        "\t\t\tif (context == null) {\n"
        "\t\t\t\treturn null;\n"
        "\t\t\t}\n"
        "\t\t\treturn suggestions.parse(\"\", context).parseResults().getContext().getRootNode();\n"
        "\t\t} catch (RuntimeException e) {\n"
        "\t\t\treturn null;\n"
        "\t\t}\n"
        "\t}\n\n"
    )
    text = text.replace("\tprivate static void patchArgument(CommandNode<?> node, int depth) {",
                        helper + "\tprivate static void patchArgument(CommandNode<?> node, int depth) {", 1)
    if "import net.minecraft.commands.SuggestionBox;" not in text:
        text = text.replace("import net.minecraft.client.Minecraft;\n",
                            "import net.minecraft.client.Minecraft;\n"
                            "import net.minecraft.commands.SuggestionBox;\n"
                            "import net.minecraft.commands.suggestions.SuggestionContext;\n", 1)
    return text


def convert_profile_screen_26_4(text: str) -> str:
    # Импорты и поля.
    text = text.replace(
        "import net.minecraft.client.renderer.texture.DynamicTexture;\n",
        "import com.mojang.blaze3d.systems.RenderSystem;\n"
        "import net.minecraft.client.renderer.texture.ExternalTextureProvider;\n"
        "import net.minecraft.client.renderer.texture.TextureResources;\n",
    )
    text = text.replace(
        "\tprivate DynamicTexture arcTexture;\n",
        "\tprivate TextureResources arcTexture;\n\tprivate NativeImage arcImage;\n",
    )
    for kind in ("avatar", "background", "frame", "flag"):
        text = re.sub(
            rf"(\tprivate Identifier {kind}Id;\n)",
            rf"\1\tprivate TextureResources {kind}Texture;\n",
            text,
        )

    # Освобождение текстур: release(...) -> releaseTexture(...) и обнуление ресурса.
    text = re.sub(
        r"(?P<indent>[ \t]*)Minecraft\.getInstance\(\)\.getTextureManager\(\)"
        r"\.release\(this\.(?P<name>avatar|background|frame|flag)Id\);\n"
        r"(?P<indent2>[ \t]*)this\.(?P=name)Id = null;\n",
        lambda m: (
            f"{m.group('indent')}releaseTexture(this.{m.group('name')}Id, this.{m.group('name')}Texture);\n"
            f"{m.group('indent2')}this.{m.group('name')}Id = null;\n"
            f"{m.group('indent2')}this.{m.group('name')}Texture = null;\n"
        ),
        text,
    )

    def replace_sized_register(m: re.Match) -> str:
        indent = m.group("indent")
        kind = m.group("kind")
        name = m.group("name")
        return (
            f"{indent}int width = image.getWidth();\n"
            f"{indent}int height = image.getHeight();\n"
            f"{indent}TextureResources texture;\n"
            f"{indent}try {{\n"
            f"{indent}\ttexture = registerTexture(id, \"{name}\", image);\n"
            f"{indent}}} finally {{\n"
            f"{indent}\timage.close();\n"
            f"{indent}}}\n"
            f"{indent}this.{kind}Width = width;\n"
            f"{indent}this.{kind}Height = height;\n"
            f"{indent}this.{kind}Id = id;\n"
            f"{indent}this.{kind}Texture = texture;"
        )

    text = re.sub(
        r"(?P<indent>[ \t]*)Minecraft\.getInstance\(\)\.getTextureManager\(\)\n"
        r"[ \t]*\.register\(id, new DynamicTexture\(\(\) -> \"(?P<name>cherryprof-(?P<kind>background|frame|flag))\", image\)\);\n"
        r"[ \t]*this\.(?P=kind)Width = image\.getWidth\(\);\n"
        r"[ \t]*this\.(?P=kind)Height = image\.getHeight\(\);\n"
        r"[ \t]*this\.(?P=kind)Id = id;",
        replace_sized_register,
        text,
    )

    text = re.sub(
        r"(?P<indent>[ \t]*)Minecraft\.getInstance\(\)\.getTextureManager\(\)\n"
        r"[ \t]*\.register\(id, new DynamicTexture\(\(\) -> \"cherryprof-avatar\", image\)\);\n",
        lambda m: (
            f"{m.group('indent')}TextureResources texture;\n"
            f"{m.group('indent')}try {{\n"
            f"{m.group('indent')}\ttexture = registerTexture(id, \"cherryprof-avatar\", image);\n"
            f"{m.group('indent')}}} finally {{\n"
            f"{m.group('indent')}\timage.close();\n"
            f"{m.group('indent')}}}\n"
        ),
        text,
    )
    text = text.replace(
        "\t\t\tthis.avatarId = id;\n",
        "\t\t\tthis.avatarId = id;\n\t\t\tthis.avatarTexture = texture;\n",
    )

    # Текстура дуги: NativeImage остаётся для обновлений, TextureResources — для GPU.
    text = text.replace(
        "\t\t\tDynamicTexture texture = new DynamicTexture(() -> \"cherryprof-arc\", image);\n"
        "\t\t\tMinecraft.getInstance().getTextureManager().register(id, texture);\n"
        "\t\t\tthis.arcId = id;\n"
        "\t\t\tthis.arcTexture = texture;\n",
        "\t\t\tTextureResources texture = registerTexture(id, \"cherryprof-arc\", image);\n"
        "\t\t\tthis.arcId = id;\n"
        "\t\t\tthis.arcTexture = texture;\n"
        "\t\t\tthis.arcImage = image;\n",
    )
    text = text.replace(
        "\t\t\tNativeImage pixels = this.arcTexture.getPixels();\n",
        "\t\t\tNativeImage pixels = this.arcImage;\n",
    )
    text = text.replace(
        "\t\t\tthis.arcTexture.upload();\n",
        "\t\t\tpixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(),\n"
        "\t\t\t\t\tthis.arcTexture.texture());\n",
    )

    # Освобождение дуги при закрытии окна (в 1.21.11 его не было).
    text = text.replace(
        "Minecraft.getInstance().getTextureManager().release(this.arcId);",
        "releaseTexture(this.arcId, this.arcTexture);",
    )
    close_index = text.find("public void onClose()")
    if close_index >= 0:
        close_text = text[close_index:]
        arc_image_close = (
            "\t\tif (this.arcImage != null) {\n"
            "\t\t\tthis.arcImage.close();\n"
            "\t\t\tthis.arcImage = null;\n"
            "\t\t}\n"
        )
        arc_release = (
            "\t\tif (this.arcId != null) {\n"
            "\t\t\treleaseTexture(this.arcId, this.arcTexture);\n"
            "\t\t\tthis.arcId = null;\n"
            "\t\t\tthis.arcTexture = null;\n"
            "\t\t}\n"
        )
        marker = "\t\tsuper.onClose();\n"
        if "this.arcId != null" not in close_text and marker in close_text:
            text = text.replace(marker, arc_release + arc_image_close + marker, 1)
        elif "this.arcImage != null" not in close_text and marker in close_text:
            text = text.replace(marker, arc_image_close + marker, 1)

    helpers = (
        "\tprivate static TextureResources registerTexture(Identifier id, String name, NativeImage image) {\n"
        "\t\tTextureResources resources = TextureResources.from2dImage(() -> name, image);\n"
        "\t\ttry {\n"
        "\t\t\tMinecraft.getInstance().getTextureManager()\n"
        "\t\t\t\t\t.registerProvider(id, new ExternalTextureProvider(resources));\n"
        "\t\t} catch (RuntimeException e) {\n"
        "\t\t\tresources.close();\n"
        "\t\t\tthrow e;\n"
        "\t\t}\n"
        "\t\treturn resources;\n"
        "\t}\n\n"
        "\tprivate static void releaseTexture(Identifier id, TextureResources resources) {\n"
        "\t\tif (id != null) {\n"
        "\t\t\tMinecraft.getInstance().getTextureManager().release(id);\n"
        "\t\t}\n"
        "\t\tif (resources != null) {\n"
        "\t\t\tresources.close();\n"
        "\t\t}\n"
        "\t}\n\n"
    )
    text = text.replace("\t@Override\n\tpublic void onClose() {",
                        helpers + "\t@Override\n\tpublic void onClose() {", 1)
    return text


def convert_26_4(text: str, filename: str = "") -> str:
    text = text.replace(
        "import net.minecraft.client.renderer.RenderPipelines;",
        "import net.minecraft.client.gui.GuiPipeline;",
    )
    text = text.replace("RenderPipelines.GUI_TEXTURED", "GuiPipeline.TEXTURED")
    text = text.replace("Mth.clamp(", "Math.clamp(")
    text = text.replace(
        "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)",
        "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F, 1.0F)",
    )
    old_signature = "public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {"
    new_signature = "public void extractRenderState(GuiGraphicsExtractor context) {"
    if old_signature in text:
        text = text.replace(old_signature, new_signature)
        body = extract_method_body(text, new_signature)
        if body is not None and re.search(r"\b(mouseX|mouseY)\b", body):
            text = text.replace(
                new_signature + "\n",
                new_signature + "\n\t\tint mouseX = context.mouseX();\n\t\tint mouseY = context.mouseY();\n",
                1,
            )
    if filename == "ProfileStats.java":
        text = convert_profile_stats_26_4(text)
    elif filename == "NicknameSuggestions.java":
        text = convert_nickname_suggestions_26_4(text)
    elif filename == "ProfileScreen.java":
        text = convert_profile_screen_26_4(text)
    return text


def convert(text: str, version: str = "26.1", filename: str = "") -> str:
    for old, new in REPLACEMENTS:
        text = text.replace(old, new)

    # Текст в 26.x рисуется через context.text(font, ...).
    text = re.sub(r"context\.drawTextWithShadow\(this\.font, text, 0, 0, withAlpha\(([^;]+)\)\);",
                  r"context.text(this.font, text, 0, 0, withAlpha(\1), true);", text)
    text = re.sub(r"context\.drawTextWithShadow\(this\.font, text, 0, 0, ([^;]+)\);",
                  r"context.text(this.font, text, 0, 0, \1, true);", text)

    # Ширина текста — font.width, у картинки остаётся getWidth.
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

    number = version_number(version)
    if number >= (26, 2):
        text = convert_26_2(text)
    if number >= (26, 3):
        text = convert_26_3(text)
    if number >= (26, 4):
        text = convert_26_4(text, filename)
    return text


def parse_version(argv: list[str]) -> str:
    version = argv[0] if argv else "26.1"
    if version not in VERSIONS:
        raise SystemExit(f"Неизвестная версия {version}. Доступны: {', '.join(VERSIONS)}.")
    return version


def main() -> None:
    version = parse_version(sys.argv[1:])
    target = HERE.parent / f"Profiles-{version}"
    if not target.exists():
        raise SystemExit(f"Нет папки {target}. Скрипт ждёт рядом папку Profiles-{version}.")

    target_java = target / "src/main/java/pizza/cherry/prof"
    target_mixins = target_java / "mixin"
    target_lang = target / "src/main/resources/assets/cherryprof/lang"
    target_resources = target / "src/main/resources"

    for name in SHARED:
        shutil.copy2(SOURCE_JAVA / name, target_java / name)
        print("копия      ", name)

    target_lang.mkdir(parents=True, exist_ok=True)
    for path in SOURCE_LANG.glob("*.json"):
        shutil.copy2(path, target_lang / path.name)
        print("копия языка", path.name)

    rank_source = SOURCE_RESOURCES / "assets/cherryprof/textures/gui/ranks"
    rank_target = target_resources / "assets/cherryprof/textures/gui/ranks"
    if rank_source.exists():
        rank_target.mkdir(parents=True, exist_ok=True)
        icons = list(rank_source.glob("*.png"))
        for path in icons:
            shutil.copy2(path, rank_target / path.name)
        print("копия значков рангов", len(icons))

    for name in RENAMED:
        text = (SOURCE_JAVA / name).read_text(encoding="utf-8")
        (target_java / name).write_text(convert(text, version, name), encoding="utf-8", newline="\r\n")
        print("перенос    ", name)

    target_mixins.mkdir(parents=True, exist_ok=True)
    for name in MIXINS:
        text = (SOURCE_MIXINS / name).read_text(encoding="utf-8")
        (target_mixins / name).write_text(convert_mixin(text, version), encoding="utf-8", newline="\r\n")
        print("миксин     ", name)

    mixins_json = (SOURCE_RESOURCES / "cherryprof.mixins.json").read_text(encoding="utf-8")
    # 26.x не обфусцирован: имена классов в миксинах совпадают с рантаймом, refmap не нужен.
    mixins_json = re.sub(r'^\s*"refmap":.*\n', '', mixins_json, flags=re.MULTILINE)
    (target_resources / "cherryprof.mixins.json").write_text(
        mixins_json.replace("JAVA_21", "JAVA_25"), encoding="utf-8", newline="\r\n")
    print("перенос     cherryprof.mixins.json")

    print(f"Готово ({version}). Соберите обе версии: ./gradlew build в обеих папках.")


if __name__ == "__main__":
    main()
