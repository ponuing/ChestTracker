package red.jackf.chesttracker.impl.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import red.jackf.chesttracker.impl.gui.GuiConstants;
import red.jackf.chesttracker.impl.gui.util.TextColours;
import red.jackf.chesttracker.impl.util.GuiUtil;

public abstract class BaseUtilScreen extends Screen {
    protected int menuWidth;
    protected int menuHeight;
    protected int left;
    protected int top;

    protected BaseUtilScreen(Component title) {
        super(title);
    }

    @Override
    protected void init() {
        super.init();

        this.menuWidth = GuiConstants.UTIL_GUI_WIDTH;
        this.menuHeight = GuiConstants.UTIL_GUI_HEIGHT;

        this.left = (this.width - menuWidth) / 2;
        this.top = (this.height - menuHeight) / 2;
    }

    @Override
    public void extractBackground(@NotNull GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        graphics.blitSprite(GuiPipeline.TEXTURED, GuiUtil.BACKGROUND_SPRITE, this.left, this.top, this.menuWidth, this.menuHeight);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        graphics.text(Minecraft.getInstance().font, this.title, left + GuiConstants.MARGIN, this.top + GuiConstants.MARGIN, TextColours.getLabelColour(), false);
    }
}
