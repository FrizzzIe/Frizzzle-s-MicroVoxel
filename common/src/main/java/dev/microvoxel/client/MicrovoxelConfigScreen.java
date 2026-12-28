package dev.microvoxel.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import dev.microvoxel.client.SettingsDraft.Category;
import dev.microvoxel.client.SettingsDraft.OptionId;
import dev.microvoxel.client.SettingsDraft.Scope;
import dev.microvoxel.client.SettingsDraft.Section;
import dev.microvoxel.client.SettingsDraft.ValueDisplay;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.config.ViewSettings;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
//? if >=1.21.9 {
/*import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
*///?}

/**
 * Categorized, searchable, scrollable settings screen for {@link MicrovoxelConfig}.
 */
public final class MicrovoxelConfigScreen extends Screen {
	private static final int MAX_SHELL_WIDTH = 740;
	private static final int MAX_SHELL_HEIGHT = 440;
	private static final int ROW_HEIGHT = 28;
	private static final int ROW_GAP = 4;
	private static final int SECTION_HEIGHT = 18;
	private static final int SCROLLBAR_W = 4;

	private static final int C_BACKDROP = 0x5806090F;
	private static final int C_SHELL_BG = 0xF011161F;
	private static final int C_SHELL_BORDER = 0xFF2B3544;
	private static final int C_CHROME_BG = 0xFF151C28;
	private static final int C_SIDEBAR_BG = 0xFF131924;
	private static final int C_INSPECTOR_BG = 0xFF141B26;
	private static final int C_DIVIDER = 0xFF242E3D;
	private static final int C_ROW_BG = 0xFF1A2230;
	private static final int C_ROW_HOVER = 0xFF222D3F;
	private static final int C_ROW_SELECTED = 0xFF202A3B;
	private static final int C_ROW_DISABLED = 0xFF151B25;
	private static final int C_ROW_BORDER = 0xFF253041;
	private static final int C_ROW_BORDER_HOVER = 0xFF3E526E;
	private static final int C_ROW_BORDER_DISABLED = 0xFF1E2633;

	private static final int C_TEXT_PRIMARY = 0xFFF3F6FA;
	private static final int C_TEXT_SECONDARY = 0xFFA9B4C4;
	private static final int C_TEXT_MUTED = 0xFF708096;
	private static final int C_TEXT_DISABLED = 0xFF566275;

	private static final int C_GREEN = 0xFF4ADE80;
	private static final int C_GREEN_DARK = 0xFF1F4E37;
	private static final int C_GREEN_BORDER = 0xFF34A867;
	private static final int C_SKY = 0xFF38BDF8;
	private static final int C_SKY_DARK = 0xFF183D56;
	private static final int C_AMBER = 0xFFF59E0B;
	private static final int C_AMBER_TEXT = 0xFFFBBF24;
	private static final int C_AMBER_BG = 0x2AF59E0B;
	private static final int C_AMBER_BORDER = 0x70F59E0B;
	private static final int C_RED_TEXT = 0xFFFCA5A5;
	private static final int C_RED_BG = 0x2AEF4444;
	private static final int C_RED_BORDER = 0x66EF4444;
	private static final int C_INFO_BG = 0x2238BDF8;
	private static final int C_INFO_BORDER = 0x5538BDF8;

	private final Screen parent;
	private final SettingsDraft draft;

	private Category activeCategory = Category.TERRAIN;
	private OptionId selectedOption;
	private OptionId hoveredOption;
	private OptionId draggingSlider;
	private boolean draggingScrollbar;
	private int scrollbarDragAnchorY;
	private double scrollbarDragStartOffset;

	private String searchQuery = "";
	private EditBox searchBox;

	private double scrollOffset;
	private int maxScroll;
	private int totalListHeight;
	private double inspectorScroll;
	private int inspectorMaxScroll;

	private boolean compact;
	private int shellX, shellY, shellW, shellH;
	private int headerH, footerH, tabBarH, descStripH;
	private int sidebarX, sidebarW, listX, listW, bodyY, bodyH, inspectorX, inspectorW, descStripY;
	private int contentX, contentW;
	private int searchFrameX, searchFrameY, searchFrameW, searchFrameH, clearX, clearY, clearSize;

	private final Rect resetTabRect = new Rect();
	private final Rect resetAllRect = new Rect();
	private final Rect cancelRect = new Rect();
	private final Rect saveRect = new Rect();
	private final Rect[] categoryRects = new Rect[Category.values().length];
	private final Rect scrollbarTrackRect = new Rect();
	private final Rect scrollbarThumbRect = new Rect();

	private final List<ListItem> items = new ArrayList<>();

	public MicrovoxelConfigScreen(Screen parent) {
		super(Component.translatable("microvoxel.settings.title"));
		this.parent = parent;
		this.draft = new SettingsDraft(MicrovoxelConfig.terrain(), MicrovoxelConfig.view(),
				DarkTerrain.hasLodMod(), effectiveRenderDistance(Minecraft.getInstance()));
		for (int i = 0; i < categoryRects.length; i++) {
			categoryRects[i] = new Rect();
		}
	}

	@Override
	protected void init() {
		draft.setRenderDistance(effectiveRenderDistance(minecraft));
		computeLayout();
		initSearchBox();
		rebuildListItems();
	}

	@Override
	protected void repositionElements() {
		String preserved = searchBox != null ? searchBox.getValue() : searchQuery;
		boolean wasFocused = searchBox != null && searchBox.isFocused();
		clearWidgets();
		searchQuery = preserved;
		draft.setRenderDistance(effectiveRenderDistance(minecraft));
		computeLayout();
		initSearchBox();
		if (wasFocused) {
			setFocused(searchBox);
			searchBox.setFocused(true);
		}
		rebuildListItems();
	}

	private static int effectiveRenderDistance(Minecraft client) {
		return client != null && client.options != null ? client.options.getEffectiveRenderDistance() : 12;
	}

	private void initSearchBox() {
		int boxX = searchFrameX + 16;
		int boxW = Math.max(24, searchFrameW - 32);
		int boxY = searchFrameY + 5;
		searchBox = new EditBox(font, boxX, boxY, boxW, 12, Component.translatable("microvoxel.settings.search"));
		searchBox.setBordered(false);
		searchBox.setMaxLength(64);
		searchBox.setTextColor(C_TEXT_PRIMARY);
		searchBox.setHint(Component.translatable("microvoxel.settings.search.hint"));
		searchBox.setValue(searchQuery);
		searchBox.setResponder(text -> {
			if (!text.equals(searchQuery)) {
				searchQuery = text;
				scrollOffset = 0;
				inspectorScroll = 0;
				rebuildListItems();
			}
		});
		addRenderableWidget(searchBox);
	}

	private void computeLayout() {
		int padX = width < 560 ? 6 : 14;
		int padY = height < 300 ? 4 : 10;
		shellW = Math.min(MAX_SHELL_WIDTH, Math.max(280, width - padX * 2));
		shellH = Math.min(MAX_SHELL_HEIGHT, Math.max(200, height - padY * 2));
		shellX = (width - shellW) / 2;
		shellY = (height - shellH) / 2;

		compact = shellW < 520 || shellH < 250;
		headerH = compact ? 30 : 34;
		footerH = compact ? 30 : 32;

		searchFrameW = compact ? Math.min(150, Math.max(92, shellW / 3)) : Math.min(206, Math.max(132, shellW / 4));
		searchFrameH = 18;
		searchFrameX = shellX + shellW - 10 - searchFrameW;
		searchFrameY = shellY + (headerH - searchFrameH) / 2;
		clearSize = 14;
		clearX = searchFrameX + searchFrameW - clearSize - 2;
		clearY = searchFrameY + 2;

		if (!compact) {
			sidebarW = 112;
			inspectorW = shellW >= 650 ? 186 : 162;
			sidebarX = shellX + 1;
			listX = sidebarX + sidebarW + 1;
			listW = shellW - sidebarW - inspectorW - 4;
			inspectorX = listX + listW + 1;
			bodyY = shellY + headerH + 1;
			bodyH = shellH - headerH - footerH - 2;

			int tabY = bodyY + 8;
			Category[] cats = Category.values();
			for (int i = 0; i < cats.length; i++) {
				categoryRects[i].set(sidebarX + 6, tabY + i * 28, sidebarW - 12, 24);
			}
		} else {
			tabBarH = 22;
			descStripH = 40;
			sidebarW = 0;
			inspectorW = 0;
			listX = shellX + 1;
			listW = shellW - 2;
			bodyY = shellY + headerH + 1 + tabBarH + 1;
			bodyH = Math.max(60, shellH - headerH - footerH - tabBarH - descStripH - 4);
			descStripY = bodyY + bodyH + 1;

			Category[] cats = Category.values();
			int tabAreaW = shellW - 12;
			int eachW = tabAreaW / cats.length;
			for (int i = 0; i < cats.length; i++) {
				int rx = shellX + 6 + i * eachW;
				int rw = (i == cats.length - 1) ? (shellX + 6 + tabAreaW - rx) : (eachW - 3);
				categoryRects[i].set(rx, shellY + headerH + 3, rw, tabBarH - 4);
			}
		}

		int listPad = compact ? 6 : 8;
		contentX = listX + listPad;
		contentW = Math.max(120, listW - listPad * 2 - (SCROLLBAR_W + 4));

		computeFooterLayout();
	}

	private void computeFooterLayout() {
		int btnY = shellY + shellH - footerH + (footerH - 20) / 2;
		int btnH = 20;
		if (compact) {
			int gap = 4;
			int avail = shellW - 12 - gap * 3;
			int w1 = avail / 4;
			int w2 = avail / 4;
			int w3 = avail / 4;
			int w4 = avail - w1 - w2 - w3;
			int x = shellX + 6;
			resetTabRect.set(x, btnY, w1, btnH);
			x += w1 + gap;
			resetAllRect.set(x, btnY, w2, btnH);
			x += w2 + gap;
			cancelRect.set(x, btnY, w3, btnH);
			x += w3 + gap;
			saveRect.set(x, btnY, w4, btnH);
		} else {
			int wTab = Math.max(76, font.width(Component.translatable("microvoxel.settings.resetTab")) + 16);
			int wAll = Math.max(76, font.width(Component.translatable("microvoxel.settings.resetAll")) + 16);
			resetTabRect.set(shellX + 10, btnY, wTab, btnH);
			resetAllRect.set(shellX + 10 + wTab + 6, btnY, wAll, btnH);

			Component saveLabel = draft.changedCount() > 0
					? Component.translatable("microvoxel.settings.save")
					: CommonComponents.GUI_DONE;
			int wSave = Math.max(88, font.width(saveLabel) + 20);
			int wCancel = Math.max(66, font.width(CommonComponents.GUI_CANCEL) + 18);
			saveRect.set(shellX + shellW - 10 - wSave, btnY, wSave, btnH);
			cancelRect.set(saveRect.x - 6 - wCancel, btnY, wCancel, btnH);
		}
	}

	private boolean isSearching() {
		return searchQuery != null && !searchQuery.trim().isEmpty();
	}

	private void rebuildListItems() {
		items.clear();
		int y = 6;

		boolean searching = isSearching();
		List<OptionId> displayed;
		if (searching) {
			displayed = draft.search(
					searchQuery,
					id -> Component.translatable(id.labelKey()).getString(),
					id -> Component.translatable(id.tooltipKey()).getString());
			String key = displayed.isEmpty() ? "microvoxel.settings.search.empty" : "microvoxel.settings.search.results";
			Component bannerText = displayed.isEmpty()
					? Component.translatable(key)
					: Component.translatable(key, displayed.size());
			int bannerH = measureBannerHeight(bannerText, contentW);
			items.add(ListItem.banner(y, bannerH, bannerText, false));
			y += bannerH + 6;
		} else {
			displayed = draft.visibleOptionsIn(activeCategory);
			boolean disabledMaster = (activeCategory == Category.TERRAIN || activeCategory == Category.FEATURES)
					&& !draft.getBoolean(OptionId.ENABLED);
			Component bannerText = disabledMaster
					? Component.translatable("microvoxel.settings.banner.disabled")
					: Component.translatable("microvoxel.settings.banner." + activeCategory.key);
			int bannerH = measureBannerHeight(bannerText, contentW);
			items.add(ListItem.banner(y, bannerH, bannerText, disabledMaster));
			y += bannerH + 6;
		}

		Section lastSection = null;
		Category lastCategory = null;
		for (OptionId option : displayed) {
			if (option.section != lastSection || (searching && option.category != lastCategory)) {
				if (lastSection != null) {
					y += 4;
				}
				Component sectionLabel = searching
						? Component.literal(
								Component.translatable(option.category.titleKey()).getString()
										+ " · "
										+ Component.translatable(option.section.titleKey()).getString())
						: Component.translatable(option.section.titleKey());
				items.add(ListItem.section(y, SECTION_HEIGHT, sectionLabel));
				y += SECTION_HEIGHT + 2;
				lastSection = option.section;
				lastCategory = option.category;
			}
			items.add(ListItem.option(y, ROW_HEIGHT, option, !searching && option.indented));
			y += ROW_HEIGHT + ROW_GAP;
		}

		totalListHeight = y + 4;
		maxScroll = Math.max(0, totalListHeight - bodyH);
		scrollOffset = Math.clamp(scrollOffset, 0, maxScroll);
		updateScrollbarGeometry();

		if (selectedOption != null && !displayed.contains(selectedOption)) {
			selectedOption = displayed.isEmpty() ? null : displayed.get(0);
			inspectorScroll = 0;
		}
		computeFooterLayout();
	}

	private int measureBannerHeight(Component text, int availableW) {
		List<FormattedCharSequence> lines = font.split(text, Math.max(60, availableW - 16));
		return Math.max(22, lines.size() * 10 + 10);
	}

	private void updateScrollbarGeometry() {
		if (maxScroll <= 0) {
			scrollbarTrackRect.set(0, 0, 0, 0);
			scrollbarThumbRect.set(0, 0, 0, 0);
			return;
		}
		int trackX = listX + listW - SCROLLBAR_W - 4;
		int trackY = bodyY + 4;
		int trackH = bodyH - 8;
		scrollbarTrackRect.set(trackX, trackY, SCROLLBAR_W, trackH);

		int thumbH = Math.max(22, (int) Math.round(trackH * (bodyH / (double) totalListHeight)));
		int travel = Math.max(1, trackH - thumbH);
		int thumbY = trackY + (int) Math.round((scrollOffset / maxScroll) * travel);
		scrollbarThumbRect.set(trackX, thumbY, SCROLLBAR_W, thumbH);
	}

	//? if <1.21 {
	/*@Override
	public void renderBackground(GuiGraphics g) {
		super.renderBackground(g);
		renderBackdropChrome(g);
	}
	private void renderBackdropChrome(GuiGraphics g) {
	*///?} else {
	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
	//?}
		g.fill(0, 0, width, height, C_BACKDROP);

		// Main shell backdrop + frame
		g.fill(shellX, shellY, shellX + shellW, shellY + shellH, C_SHELL_BG);
		drawOutline(g, shellX, shellY, shellW, shellH, C_SHELL_BORDER);

		// Header & footer strips
		g.fill(shellX + 1, shellY + 1, shellX + shellW - 1, shellY + headerH, C_CHROME_BG);
		g.fill(shellX + 1, shellY + headerH, shellX + shellW - 1, shellY + headerH + 1, C_DIVIDER);

		int footerTop = shellY + shellH - footerH;
		g.fill(shellX + 1, footerTop, shellX + shellW - 1, shellY + shellH - 1, C_CHROME_BG);
		g.fill(shellX + 1, footerTop - 1, shellX + shellW - 1, footerTop, C_DIVIDER);

		// Search box backdrop rendered behind EditBox renderable
		g.fill(searchFrameX, searchFrameY, searchFrameX + searchFrameW, searchFrameY + searchFrameH, 0xFF0D1117);

		if (!compact) {
			g.fill(sidebarX, bodyY, sidebarX + sidebarW, bodyY + bodyH, C_SIDEBAR_BG);
			g.fill(sidebarX + sidebarW, bodyY, sidebarX + sidebarW + 1, bodyY + bodyH, C_DIVIDER);
			g.fill(inspectorX, bodyY, inspectorX + inspectorW, bodyY + bodyH, C_INSPECTOR_BG);
			g.fill(inspectorX - 1, bodyY, inspectorX, bodyY + bodyH, C_DIVIDER);
		} else {
			g.fill(shellX + 1, shellY + headerH + 1, shellX + shellW - 1, shellY + headerH + 1 + tabBarH, C_SIDEBAR_BG);
			g.fill(shellX + 1, bodyY - 1, shellX + shellW - 1, bodyY, C_DIVIDER);
			g.fill(shellX + 1, descStripY - 1, shellX + shellW - 1, descStripY, C_DIVIDER);
			g.fill(shellX + 1, descStripY, shellX + shellW - 1, descStripY + descStripH, C_INSPECTOR_BG);
		}
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		//? if <1.21 {
		/*renderBackground(g);
		*///?}
		super.render(g, mouseX, mouseY, partialTick);

		updateHoveredOption(mouseX, mouseY);
		renderHeader(g, mouseX, mouseY);
		renderCategories(g, mouseX, mouseY);
		renderOptionList(g, mouseX, mouseY);
		if (!compact) {
			renderInspector(g);
		} else {
			renderCompactDescriptionStrip(g);
		}
		renderFooter(g, mouseX, mouseY);
	}

	private void renderHeader(GuiGraphics g, int mouseX, int mouseY) {
		int titleY = shellY + (headerH - 9) / 2;
		int titleX = shellX + 12;
		g.drawString(font, title, titleX, titleY, C_TEXT_PRIMARY);

		int changed = draft.changedCount();
		if (changed > 0 && !compact) {
			Component badge = Component.translatable("microvoxel.settings.unsaved", changed);
			int bw = font.width(badge) + 12;
			int bx = titleX + font.width(title) + 10;
			int by = shellY + (headerH - 14) / 2;
			if (bx + bw + 8 < searchFrameX) {
				g.fill(bx, by, bx + bw, by + 14, C_AMBER_BG);
				drawOutline(g, bx, by, bw, 14, C_AMBER_BORDER);
				g.drawString(font, badge, bx + 6, by + 3, C_AMBER_TEXT, false);
			}
		}

		boolean focused = searchBox != null && searchBox.isFocused();
		boolean hovered = isInside(mouseX, mouseY, searchFrameX, searchFrameY, searchFrameW, searchFrameH);
		int searchBorder = focused ? C_SKY : (hovered ? C_ROW_BORDER_HOVER : C_ROW_BORDER);
		drawOutline(g, searchFrameX, searchFrameY, searchFrameW, searchFrameH, searchBorder);
		drawSearchIcon(g, searchFrameX + 5, searchFrameY + 5, focused ? C_SKY : C_TEXT_MUTED);

		if (isSearching()) {
			boolean clearHover = isInside(mouseX, mouseY, clearX, clearY, clearSize, clearSize);
			if (clearHover) {
				g.fill(clearX, clearY, clearX + clearSize, clearY + clearSize, 0xFF283344);
			}
			g.drawCenteredString(font, "×", clearX + clearSize / 2, clearY + 3, clearHover ? C_TEXT_PRIMARY : C_TEXT_SECONDARY);
		}
	}

	private void renderCategories(GuiGraphics g, int mouseX, int mouseY) {
		boolean searching = isSearching();
		Category[] cats = Category.values();
		for (int i = 0; i < cats.length; i++) {
			Category cat = cats[i];
			Rect r = categoryRects[i];
			boolean active = !searching && activeCategory == cat;
			boolean hover = r.contains(mouseX, mouseY);
			int accent = categoryAccent(cat);

			if (active) {
				g.fill(r.x, r.y, r.x + r.w, r.y + r.h, 0xFF1F2938);
				drawOutline(g, r.x, r.y, r.w, r.h, 0xFF334359);
				if (!compact) {
					g.fill(r.x, r.y + 3, r.x + 3, r.y + r.h - 3, accent);
				} else {
					g.fill(r.x + 3, r.y + r.h - 2, r.x + r.w - 3, r.y + r.h, accent);
				}
			} else if (hover) {
				g.fill(r.x, r.y, r.x + r.w, r.y + r.h, 0xFF1A222F);
			}

			Component label = Component.translatable(cat.titleKey());
			int textColor = active ? C_TEXT_PRIMARY : (hover ? C_TEXT_SECONDARY : C_TEXT_MUTED);
			if (!compact) {
				drawCategoryIcon(g, cat, r.x + 9, r.y + 7, active ? accent : textColor);
				g.drawString(font, label, r.x + 23, r.y + 8, textColor, false);
				if (draft.categoryChangedCount(cat) > 0) {
					g.fill(r.x + r.w - 10, r.y + r.h / 2 - 2, r.x + r.w - 6, r.y + r.h / 2 + 2, C_AMBER);
				}
			} else {
				g.drawCenteredString(font, label, r.x + r.w / 2, r.y + (r.h - 8) / 2, textColor);
				if (draft.categoryChangedCount(cat) > 0) {
					g.fill(r.x + r.w - 6, r.y + 3, r.x + r.w - 3, r.y + 6, C_AMBER);
				}
			}
		}
	}

	private void renderOptionList(GuiGraphics g, int mouseX, int mouseY) {
		updateScrollbarGeometry();
		g.enableScissor(listX + 1, bodyY, listX + listW - 1, bodyY + bodyH);
		try {
			int scroll = (int) Math.round(scrollOffset);
			for (ListItem item : items) {
				int itemY = bodyY + item.yOffset - scroll;
				if (itemY + item.height < bodyY || itemY > bodyY + bodyH) {
					continue;
				}
				switch (item.kind) {
					case BANNER -> renderBanner(g, item, contentX, itemY, contentW);
					case SECTION -> renderSectionHeader(g, item, contentX, itemY, contentW);
					case OPTION -> renderOptionRow(g, item, contentX, itemY, contentW, mouseX, mouseY);
				}
			}
		} finally {
			g.disableScissor();
		}

		if (maxScroll > 0) {
			g.fill(scrollbarTrackRect.x, scrollbarTrackRect.y, scrollbarTrackRect.right(), scrollbarTrackRect.bottom(), 0x401E293B);
			boolean thumbHot = draggingScrollbar || scrollbarThumbRect.contains(mouseX, mouseY);
			int thumbColor = thumbHot ? 0xFF64748B : 0xFF3E4C61;
			g.fill(scrollbarThumbRect.x, scrollbarThumbRect.y, scrollbarThumbRect.right(), scrollbarThumbRect.bottom(), thumbColor);
		}
	}

	private void renderBanner(GuiGraphics g, ListItem item, int x, int y, int w) {
		int bg = item.warning ? C_AMBER_BG : C_INFO_BG;
		int border = item.warning ? C_AMBER_BORDER : C_INFO_BORDER;
		int textCol = item.warning ? C_AMBER_TEXT : 0xFFBAE6FD;
		g.fill(x, y, x + w, y + item.height, bg);
		drawOutline(g, x, y, w, item.height, border);
		List<FormattedCharSequence> lines = font.split(item.text, Math.max(60, w - 16));
		int ty = y + (item.height - lines.size() * 10) / 2 + 1;
		for (FormattedCharSequence line : lines) {
			g.drawString(font, line, x + 8, ty, textCol, false);
			ty += 10;
		}
	}

	private void renderSectionHeader(GuiGraphics g, ListItem item, int x, int y, int w) {
		g.drawString(font, item.text, x + 2, y + 4, C_TEXT_MUTED, false);
		int textW = font.width(item.text);
		int lineX = x + textW + 8;
		if (lineX < x + w - 4) {
			g.fill(lineX, y + 8, x + w, y + 9, C_DIVIDER);
		}
	}

	private void renderOptionRow(GuiGraphics g, ListItem item, int baseX, int y, int baseW, int mouseX, int mouseY) {
		OptionId id = item.option;
		boolean active = draft.isActive(id);
		boolean hovered = hoveredOption == id || draggingSlider == id;
		boolean selected = selectedOption == id;

		int x = item.indented ? baseX + 12 : baseX;
		int w = item.indented ? baseW - 12 : baseW;

		if (item.indented) {
			int lineCol = active ? 0xFF36455A : 0xFF222B38;
			g.fill(baseX + 4, y + 2, baseX + 5, y + 14, lineCol);
			g.fill(baseX + 4, y + 14, baseX + 10, y + 15, lineCol);
		}

		int bg = !active ? C_ROW_DISABLED : (hovered ? C_ROW_HOVER : (selected ? C_ROW_SELECTED : C_ROW_BG));
		int border = !active ? C_ROW_BORDER_DISABLED : (hovered ? C_ROW_BORDER_HOVER : C_ROW_BORDER);
		g.fill(x, y, x + w, y + item.height, bg);
		drawOutline(g, x, y, w, item.height, border);

		RowGeometry geom = computeRowGeometry(x, y, w, id.isSlider());
		boolean changed = draft.isChanged(id);
		boolean isDef = draft.isDefault(id);

		int labelX = x + 9;
		if (changed) {
			g.fill(labelX, y + 12, labelX + 4, y + 16, C_AMBER);
			labelX += 8;
		}

		String rawLabel = Component.translatable(id.labelKey()).getString();
		int maxLabelW = Math.max(24, geom.controlLeft - labelX - 8);
		String fitted = fitText(rawLabel, maxLabelW);
		int labelColor = !active ? C_TEXT_DISABLED : (hovered ? C_TEXT_PRIMARY : 0xFFE2E8F0);
		g.drawString(font, fitted, labelX, y + 10, labelColor, false);

		if (id.isSlider()) {
			renderSliderControl(g, id, geom, active, hovered, mouseX, mouseY);
		} else {
			renderToggleControl(g, id, geom, active);
		}

		if (!isDef) {
			boolean resetHot = geom.resetRect.contains(mouseX, mouseY);
			if (resetHot) {
				g.fill(geom.resetRect.x, geom.resetRect.y, geom.resetRect.right(), geom.resetRect.bottom(), 0xFF2D3B4F);
				drawOutline(g, geom.resetRect.x, geom.resetRect.y, geom.resetRect.w, geom.resetRect.h, 0xFF4C6382);
			} else {
				g.fill(geom.resetRect.x, geom.resetRect.y, geom.resetRect.right(), geom.resetRect.bottom(), 0xFF1F2938);
			}
			g.drawCenteredString(font, "↺", geom.resetRect.x + geom.resetRect.w / 2, geom.resetRect.y + 4,
					resetHot ? C_TEXT_PRIMARY : C_TEXT_SECONDARY);
		}
	}

	private void renderToggleControl(GuiGraphics g, OptionId id, RowGeometry geom, boolean active) {
		boolean on = draft.getBoolean(id);
		Rect sw = geom.controlRect;
		int trackBg = !active ? 0xFF1B222E : (on ? C_GREEN_DARK : 0xFF232D3F);
		int trackBorder = !active ? 0xFF2A3444 : (on ? C_GREEN_BORDER : 0xFF3A4961);
		g.fill(sw.x, sw.y, sw.right(), sw.bottom(), trackBg);
		drawOutline(g, sw.x, sw.y, sw.w, sw.h, trackBorder);

		int knobW = 12;
		int knobH = sw.h - 4;
		int knobX = on ? sw.right() - knobW - 2 : sw.x + 2;
		int knobY = sw.y + 2;
		int knobColor = !active ? 0xFF475569 : (on ? C_GREEN : 0xFF94A3B8);
		g.fill(knobX, knobY, knobX + knobW, knobY + knobH, knobColor);

		String state = Component.translatable(on ? "microvoxel.settings.value.on" : "microvoxel.settings.value.off").getString();
		int stateColor = !active ? C_TEXT_DISABLED : (on ? C_TEXT_PRIMARY : C_TEXT_MUTED);
		int textX = on ? sw.x + 5 : sw.x + knobW + 5;
		g.drawString(font, state, textX, sw.y + 4, stateColor, false);
	}

	private void renderSliderControl(GuiGraphics g, OptionId id, RowGeometry geom, boolean active, boolean rowHover, int mouseX, int mouseY) {
		Rect track = geom.sliderTrackRect;
		double norm = draft.getNormalized(id);
		boolean sliderHot = draggingSlider == id || (active && track.contains(mouseX, mouseY));

		int railY = track.y + track.h / 2 - 2;
		int railH = 4;
		g.fill(track.x, railY, track.right(), railY + railH, active ? 0xFF0E141D : 0xFF171D28);
		drawOutline(g, track.x, railY, track.w, railH, active ? 0xFF324156 : 0xFF232C3A);

		int fillW = (int) Math.round(norm * (track.w - 2));
		int fillColor = !active ? 0xFF334155 : (id.category == Category.RENDERING ? C_SKY : C_GREEN);
		if (fillW > 0) {
			g.fill(track.x + 1, railY + 1, track.x + 1 + fillW, railY + railH - 1, fillColor);
		}

		int thumbW = 6;
		int thumbH = 12;
		int thumbTravel = Math.max(0, track.w - thumbW);
		int thumbX = track.x + (int) Math.round(norm * thumbTravel);
		int thumbY = track.y + (track.h - thumbH) / 2;
		int thumbColor = !active ? 0xFF475569 : (sliderHot ? 0xFFFFFFFF : 0xFFE2E8F0);
		g.fill(thumbX, thumbY, thumbX + thumbW, thumbY + thumbH, thumbColor);
		drawOutline(g, thumbX, thumbY, thumbW, thumbH, active ? 0xFF0F172A : 0xFF1E293B);

		Component valueComp = formatValue(draft.displayValue(id));
		String valStr = fitText(valueComp.getString(), geom.valueWidth);
		int vw = font.width(valStr);
		int vx = geom.valueRight - vw;
		int valColor = !active ? C_TEXT_DISABLED : (rowHover ? C_TEXT_PRIMARY : C_TEXT_SECONDARY);
		g.drawString(font, valStr, vx, track.y + 3, valColor, false);
	}

	private void renderInspector(GuiGraphics g) {
		OptionId target = hoveredOption != null ? hoveredOption : selectedOption;
		int pad = 10;
		int x = inspectorX + pad;
		int w = inspectorW - pad * 2;
		int top = bodyY + 10;
		int bottom = bodyY + bodyH - 8;

		if (target == null) {
			Component catTitle = Component.translatable(activeCategory.titleKey());
			g.drawString(font, catTitle, x, top, C_TEXT_PRIMARY);
			int cy = top + 16;
			cy = drawPill(g, x, cy, Component.translatable(activeCategory.defaultScope.labelKey()), activeCategory.defaultScope);
			cy += 6;
			Component catDesc = Component.translatable(activeCategory.descriptionKey());
			List<FormattedCharSequence> lines = font.split(catDesc, w);
			for (FormattedCharSequence line : lines) {
				if (cy + 10 > bottom - 28) {
					break;
				}
				g.drawString(font, line, x, cy, C_TEXT_SECONDARY, false);
				cy += 11;
			}
			Component tip = Component.translatable("microvoxel.settings.inspector.hint");
			List<FormattedCharSequence> hintLines = font.split(tip, w);
			int hy = bottom - hintLines.size() * 10;
			for (FormattedCharSequence line : hintLines) {
				g.drawString(font, line, x, hy, C_TEXT_MUTED, false);
				hy += 10;
			}
			return;
		}

		int footerSummaryH = 32;
		int scrollBottom = bottom - footerSummaryH;

		List<FormattedCharSequence> titleLines = font.split(Component.translatable(target.labelKey()), w);
		int contentH = titleLines.size() * 11 + 6;
		contentH += 18; // scope pill
		String inactiveKey = draft.inactiveReasonKey(target);
		if (inactiveKey != null) {
			contentH += 18;
		}
		if (target.requirementKey != null) {
			contentH += 18;
		}
		contentH += 4;
		List<FormattedCharSequence> descLines = font.split(Component.translatable(target.tooltipKey()), w);
		contentH += descLines.size() * 11 + 6;

		int viewH = Math.max(24, scrollBottom - top);
		inspectorMaxScroll = Math.max(0, contentH - viewH);
		inspectorScroll = Math.clamp(inspectorScroll, 0, inspectorMaxScroll);

		g.enableScissor(inspectorX + 1, top, inspectorX + inspectorW - 1, scrollBottom);
		try {
			int cy = top - (int) Math.round(inspectorScroll);
			for (FormattedCharSequence line : titleLines) {
				g.drawString(font, line, x, cy, C_TEXT_PRIMARY);
				cy += 11;
			}
			cy += 5;

			cy = drawPill(g, x, cy, Component.translatable(target.scope.labelKey()), target.scope);
			if (inactiveKey != null) {
				cy += 3;
				cy = drawCustomPill(g, x, cy, w, Component.translatable(inactiveKey), C_RED_BG, C_RED_BORDER, C_RED_TEXT);
			}
			if (target.requirementKey != null) {
				cy += 3;
				cy = drawCustomPill(g, x, cy, w, Component.translatable(target.requirementKey), C_INFO_BG, C_INFO_BORDER, 0xFF93C5FD);
			}
			cy += 6;

			for (FormattedCharSequence line : descLines) {
				g.drawString(font, line, x, cy, C_TEXT_SECONDARY, false);
				cy += 11;
			}
		} finally {
			g.disableScissor();
		}

		// Bottom current/default readout
		int summaryTop = scrollBottom + 4;
		g.fill(x, summaryTop, x + w, summaryTop + 1, C_DIVIDER);
		Component curLabel = Component.translatable("microvoxel.settings.inspector.current");
		Component defLabel = Component.translatable("microvoxel.settings.inspector.default");
		Component curVal = formatValue(draft.displayValue(target));
		Component defVal = formatValue(SettingsDraft.defaultDisplayValue(target));

		g.drawString(font, curLabel, x, summaryTop + 6, C_TEXT_MUTED, false);
		g.drawString(font, curVal, x + w - font.width(curVal), summaryTop + 6,
				draft.isDefault(target) ? C_TEXT_SECONDARY : C_AMBER_TEXT, false);

		g.drawString(font, defLabel, x, summaryTop + 18, C_TEXT_MUTED, false);
		g.drawString(font, defVal, x + w - font.width(defVal), summaryTop + 18, C_TEXT_SECONDARY, false);
	}

	private void renderCompactDescriptionStrip(GuiGraphics g) {
		OptionId target = hoveredOption != null ? hoveredOption : selectedOption;
		int x = shellX + 8;
		int w = shellW - 16;
		int y = descStripY + 4;
		if (target == null) {
			g.drawString(font, Component.translatable(activeCategory.descriptionKey()), x, y + 6, C_TEXT_MUTED, false);
			return;
		}
		String titleStr = Component.translatable(target.labelKey()).getString();
		String reason = draft.inactiveReasonKey(target);
		if (reason != null) {
			titleStr += " · " + Component.translatable(reason).getString();
		}
		g.drawString(font, fitText(titleStr, w), x, y, reason != null ? C_RED_TEXT : C_TEXT_PRIMARY, false);
		List<FormattedCharSequence> lines = font.split(Component.translatable(target.tooltipKey()), w);
		int ly = y + 11;
		for (int i = 0; i < Math.min(2, lines.size()); i++) {
			g.drawString(font, lines.get(i), x, ly, C_TEXT_SECONDARY, false);
			ly += 10;
		}
	}

	private void renderFooter(GuiGraphics g, int mouseX, int mouseY) {
		boolean canResetTab = !isSearching() && !draft.isCategoryDefault(activeCategory);
		boolean canResetAll = !draft.isAllDefault();
		boolean dirty = draft.changedCount() > 0;

		drawButton(g, resetTabRect, Component.translatable("microvoxel.settings.resetTab"), canResetTab, false,
				canResetTab && resetTabRect.contains(mouseX, mouseY));
		drawButton(g, resetAllRect, Component.translatable("microvoxel.settings.resetAll"), canResetAll, false,
				canResetAll && resetAllRect.contains(mouseX, mouseY));
		drawButton(g, cancelRect, CommonComponents.GUI_CANCEL, true, false,
				cancelRect.contains(mouseX, mouseY));

		Component saveLabel = dirty ? Component.translatable("microvoxel.settings.save") : CommonComponents.GUI_DONE;
		drawButton(g, saveRect, saveLabel, true, dirty, saveRect.contains(mouseX, mouseY));
	}

	private void drawButton(GuiGraphics g, Rect r, Component label, boolean active, boolean primary, boolean hover) {
		int bg;
		int border;
		int textCol;
		if (!active) {
			bg = 0xFF171E29;
			border = 0xFF232C3B;
			textCol = C_TEXT_DISABLED;
		} else if (primary) {
			bg = hover ? 0xFF246A46 : C_GREEN_DARK;
			border = hover ? C_GREEN : C_GREEN_BORDER;
			textCol = C_TEXT_PRIMARY;
		} else {
			bg = hover ? 0xFF263347 : 0xFF1C2534;
			border = hover ? C_ROW_BORDER_HOVER : 0xFF2F3E54;
			textCol = hover ? C_TEXT_PRIMARY : C_TEXT_SECONDARY;
		}
		g.fill(r.x, r.y, r.right(), r.bottom(), bg);
		drawOutline(g, r.x, r.y, r.w, r.h, border);
		String fitted = fitText(label.getString(), Math.max(12, r.w - 8));
		g.drawCenteredString(font, fitted, r.x + r.w / 2, r.y + (r.h - 8) / 2, textCol);
	}

	private int drawPill(GuiGraphics g, int x, int y, Component text, Scope scope) {
		int bg = switch (scope) {
			case NEW_CHUNKS -> C_AMBER_BG;
			case EXISTING_WORLD -> 0x244ADE80;
			case IMMEDIATE -> C_INFO_BG;
		};
		int border = switch (scope) {
			case NEW_CHUNKS -> C_AMBER_BORDER;
			case EXISTING_WORLD -> 0x554ADE80;
			case IMMEDIATE -> C_INFO_BORDER;
		};
		int fg = switch (scope) {
			case NEW_CHUNKS -> C_AMBER_TEXT;
			case EXISTING_WORLD -> C_GREEN;
			case IMMEDIATE -> C_SKY;
		};
		return drawCustomPill(g, x, y, inspectorW - 20, text, bg, border, fg);
	}

	private int drawCustomPill(GuiGraphics g, int x, int y, int maxW, Component text, int bg, int border, int fg) {
		String fitted = fitText(text.getString(), Math.max(20, maxW - 10));
		int pw = Math.min(maxW, font.width(fitted) + 10);
		g.fill(x, y, x + pw, y + 14, bg);
		drawOutline(g, x, y, pw, 14, border);
		g.drawString(font, fitted, x + 5, y + 3, fg, false);
		return y + 14;
	}

	private String fitText(String text, int maxWidth) {
		if (maxWidth <= 6 || font.width(text) <= maxWidth) {
			return text;
		}
		int ellipsisW = font.width("…");
		if (maxWidth <= ellipsisW) {
			return "";
		}
		return font.plainSubstrByWidth(text, maxWidth - ellipsisW) + "…";
	}

	private Component formatValue(ValueDisplay display) {
		if (display.secondArg() != null) {
			return Component.translatable(display.translationKey(), display.arg(), display.secondArg());
		}
		return display.arg() == null
				? Component.translatable(display.translationKey())
				: Component.translatable(display.translationKey(), display.arg());
	}

	private static int categoryAccent(Category cat) {
		return cat == Category.RENDERING ? C_SKY : C_GREEN;
	}

	private static void drawOutline(GuiGraphics g, int x, int y, int w, int h, int color) {
		g.fill(x, y, x + w, y + 1, color);
		g.fill(x, y + h - 1, x + w, y + h, color);
		g.fill(x, y + 1, x + 1, y + h - 1, color);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	private static void drawSearchIcon(GuiGraphics g, int x, int y, int color) {
		drawOutline(g, x, y, 6, 6, color);
		g.fill(x + 5, y + 5, x + 7, y + 7, color);
		g.fill(x + 6, y + 6, x + 8, y + 8, color);
	}

	private static void drawCategoryIcon(GuiGraphics g, Category cat, int x, int y, int color) {
		switch (cat) {
			case TERRAIN -> {
				g.fill(x + 4, y + 2, x + 5, y + 9, color);
				g.fill(x + 3, y + 4, x + 6, y + 9, color);
				g.fill(x + 2, y + 6, x + 7, y + 9, color);
				g.fill(x + 1, y + 8, x + 10, y + 9, color);
				g.fill(x + 7, y + 5, x + 9, y + 8, color);
			}
			case FEATURES -> {
				g.fill(x + 2, y + 2, x + 8, y + 6, color);
				g.fill(x + 3, y + 1, x + 7, y + 7, color);
				g.fill(x + 4, y + 7, x + 6, y + 10, color);
			}
			case GAMEPLAY -> {
				g.fill(x + 4, y + 1, x + 6, y + 9, color);
				g.fill(x + 1, y + 4, x + 9, y + 6, color);
				g.fill(x + 3, y + 3, x + 7, y + 7, color);
			}
			case RENDERING -> {
				drawOutline(g, x + 1, y + 2, 9, 7, color);
				g.fill(x + 4, y + 4, x + 7, y + 7, color);
			}
		}
	}

	private void updateHoveredOption(int mouseX, int mouseY) {
		OptionId prev = hoveredOption;
		hoveredOption = null;
		if (isInside(mouseX, mouseY, listX + 1, bodyY, listW - 1, bodyH)) {
			int scroll = (int) Math.round(scrollOffset);
			for (ListItem item : items) {
				if (item.kind != ListItem.Kind.OPTION) {
					continue;
				}
				int rowY = bodyY + item.yOffset - scroll;
				int x = item.indented ? contentX + 12 : contentX;
				int w = item.indented ? contentW - 12 : contentW;
				if (isInside(mouseX, mouseY, x, rowY, w, item.height)) {
					hoveredOption = item.option;
					break;
				}
			}
		}
		if (hoveredOption != null && hoveredOption != prev && draggingSlider == null) {
			inspectorScroll = 0;
		}
	}

	private RowGeometry computeRowGeometry(int x, int y, int w, boolean slider) {
		int resetSize = 16;
		int resetX = x + w - resetSize - 6;
		int resetY = y + (ROW_HEIGHT - resetSize) / 2;
		int ctrlRight = resetX - 6;
		RowGeometry geom = new RowGeometry();
		geom.resetRect.set(resetX, resetY, resetSize, resetSize);

		int valW = compact ? 56 : 70;
		int trackW = compact ? Math.min(68, Math.max(44, w / 4)) : (w >= 300 ? 96 : 74);
		int switchW = 40;
		int switchH = 16;

		geom.valueWidth = valW;
		geom.valueRight = ctrlRight;

		geom.controlRect.set(ctrlRight - switchW, y + (ROW_HEIGHT - switchH) / 2, switchW, switchH);
		geom.sliderTrackRect.set(ctrlRight - valW - 6 - trackW, y + 7, trackW, 14);
		geom.controlLeft = slider ? geom.sliderTrackRect.x : geom.controlRect.x;
		return geom;
	}

	private boolean handleMouseClick(double mouseX, double mouseY, int button) {
		if (button != 0) {
			return false;
		}

		// Search clear button
		if (isSearching() && isInside(mouseX, mouseY, clearX, clearY, clearSize, clearSize)) {
			playClick();
			searchBox.setValue("");
			setFocused(searchBox);
			searchBox.setFocused(true);
			return true;
		}

		// Category tabs
		Category[] cats = Category.values();
		for (int i = 0; i < cats.length; i++) {
			if (categoryRects[i].contains(mouseX, mouseY)) {
				playClick();
				if (isSearching()) {
					searchBox.setValue("");
				}
				if (activeCategory != cats[i]) {
					activeCategory = cats[i];
					scrollOffset = 0;
					selectedOption = null;
					inspectorScroll = 0;
					rebuildListItems();
				}
				return true;
			}
		}

		// Footer buttons
		if (resetTabRect.contains(mouseX, mouseY)) {
			if (!isSearching() && !draft.isCategoryDefault(activeCategory)) {
				playClick();
				draft.resetCategory(activeCategory);
				rebuildListItems();
			}
			return true;
		}
		if (resetAllRect.contains(mouseX, mouseY)) {
			if (!draft.isAllDefault()) {
				playClick();
				draft.resetAll();
				rebuildListItems();
			}
			return true;
		}
		if (cancelRect.contains(mouseX, mouseY)) {
			playClick();
			onClose();
			return true;
		}
		if (saveRect.contains(mouseX, mouseY)) {
			playClick();
			saveAndClose();
			return true;
		}

		// Scrollbar click/drag
		if (maxScroll > 0 && isInside(mouseX, mouseY, scrollbarTrackRect.x - 3, scrollbarTrackRect.y, SCROLLBAR_W + 6, scrollbarTrackRect.h)) {
			if (scrollbarThumbRect.contains(mouseX, mouseY)) {
				draggingScrollbar = true;
				scrollbarDragAnchorY = (int) mouseY;
				scrollbarDragStartOffset = scrollOffset;
			} else {
				int travel = Math.max(1, scrollbarTrackRect.h - scrollbarThumbRect.h);
				double ratio = Math.clamp((mouseY - scrollbarTrackRect.y - scrollbarThumbRect.h / 2.0) / travel, 0.0, 1.0);
				scrollOffset = ratio * maxScroll;
				draggingScrollbar = true;
				scrollbarDragAnchorY = (int) mouseY;
				scrollbarDragStartOffset = scrollOffset;
				updateScrollbarGeometry();
			}
			return true;
		}

		// Option rows
		if (isInside(mouseX, mouseY, listX + 1, bodyY, listW - 1, bodyH)) {
			int scroll = (int) Math.round(scrollOffset);
			for (ListItem item : items) {
				if (item.kind != ListItem.Kind.OPTION) {
					continue;
				}
				int rowY = bodyY + item.yOffset - scroll;
				int x = item.indented ? contentX + 12 : contentX;
				int w = item.indented ? contentW - 12 : contentW;
				if (!isInside(mouseX, mouseY, x, rowY, w, item.height)) {
					continue;
				}

				OptionId id = item.option;
				selectedOption = id;
				inspectorScroll = 0;
				RowGeometry geom = computeRowGeometry(x, rowY, w, id.isSlider());

				if (!draft.isDefault(id) && geom.resetRect.contains(mouseX, mouseY)) {
					playClick();
					draft.reset(id);
					rebuildListItems();
					return true;
				}

				if (!draft.isActive(id)) {
					return true;
				}

				if (id.isSlider()) {
					if (isInside(mouseX, mouseY, geom.sliderTrackRect.x - 3, rowY, geom.sliderTrackRect.w + 6, item.height)) {
						playClick();
						draggingSlider = id;
						applySliderAt(id, geom.sliderTrackRect, mouseX);
						return true;
					}
				} else {
					playClick();
					draft.toggle(id);
					rebuildListItems();
					return true;
				}
				return true;
			}
		}
		return false;
	}

	private boolean handleMouseDrag(double mouseX, double mouseY, int button) {
		if (button != 0) {
			return false;
		}
		if (draggingScrollbar && maxScroll > 0) {
			int travel = Math.max(1, scrollbarTrackRect.h - scrollbarThumbRect.h);
			double delta = (mouseY - scrollbarDragAnchorY) / (double) travel * maxScroll;
			scrollOffset = Math.clamp(scrollbarDragStartOffset + delta, 0, maxScroll);
			updateScrollbarGeometry();
			return true;
		}
		if (draggingSlider != null) {
			int scroll = (int) Math.round(scrollOffset);
			for (ListItem item : items) {
				if (item.kind == ListItem.Kind.OPTION && item.option == draggingSlider) {
					int x = item.indented ? contentX + 12 : contentX;
					int w = item.indented ? contentW - 12 : contentW;
					RowGeometry geom = computeRowGeometry(x, bodyY + item.yOffset - scroll, w, draggingSlider.isSlider());
					applySliderAt(draggingSlider, geom.sliderTrackRect, mouseX);
					return true;
				}
			}
		}
		return false;
	}

	private boolean handleMouseRelease(int button) {
		if (button == 0 && (draggingSlider != null || draggingScrollbar)) {
			draggingSlider = null;
			draggingScrollbar = false;
			return true;
		}
		return false;
	}

	private void applySliderAt(OptionId id, Rect track, double mouseX) {
		double t = Math.clamp((mouseX - track.x) / (double) Math.max(1, track.w), 0.0, 1.0);
		draft.setNormalized(id, t);
		computeFooterLayout();
	}

	private boolean handleKeyPress(int keyCode, boolean ctrlDown) {
		if (ctrlDown && keyCode == InputConstants.KEY_F && searchBox != null) {
			setFocused(searchBox);
			searchBox.setFocused(true);
			return true;
		}
		if (keyCode == InputConstants.KEY_ESCAPE) {
			if (isSearching() && searchBox != null) {
				searchBox.setValue("");
				return true;
			}
			onClose();
			return true;
		}
		return false;
	}

	//? if >=1.21.9 {
	/*@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0 && isSearching() && isInside(event.x(), event.y(), clearX, clearY, clearSize, clearSize)) {
			return handleMouseClick(event.x(), event.y(), event.button());
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		setFocused(null);
		return handleMouseClick(event.x(), event.y(), event.button());
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (handleMouseDrag(event.x(), event.y(), event.button())) {
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (handleMouseRelease(event.button())) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (handleKeyPress(event.key(), event.hasControlDown())) {
			return true;
		}
		return super.keyPressed(event);
	}
	*///?} else {
	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button == 0 && isSearching() && isInside(mouseX, mouseY, clearX, clearY, clearSize, clearSize)) {
			return handleMouseClick(mouseX, mouseY, button);
		}
		if (super.mouseClicked(mouseX, mouseY, button)) {
			return true;
		}
		setFocused(null);
		return handleMouseClick(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
		if (handleMouseDrag(mouseX, mouseY, button)) {
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (handleMouseRelease(button)) {
			return true;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (handleKeyPress(keyCode, Screen.hasControlDown())) {
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}
	//?}

	//? if <1.21 {
	/*@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!compact && isInside(mouseX, mouseY, inspectorX, bodyY, inspectorW, bodyH) && inspectorMaxScroll > 0) {
			inspectorScroll = Math.clamp(inspectorScroll - scrollY * 18.0, 0, inspectorMaxScroll);
			return true;
		}
		if (isInside(mouseX, mouseY, listX, bodyY, listW, bodyH) && maxScroll > 0) {
			scrollOffset = Math.clamp(scrollOffset - scrollY * 22.0, 0, maxScroll);
			updateScrollbarGeometry();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollY);
	}
	*///?} else {
	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (!compact && isInside(mouseX, mouseY, inspectorX, bodyY, inspectorW, bodyH) && inspectorMaxScroll > 0) {
			inspectorScroll = Math.clamp(inspectorScroll - scrollY * 18.0, 0, inspectorMaxScroll);
			return true;
		}
		if (isInside(mouseX, mouseY, listX, bodyY, listW, bodyH) && maxScroll > 0) {
			scrollOffset = Math.clamp(scrollOffset - scrollY * 22.0, 0, maxScroll);
			updateScrollbarGeometry();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}
	//?}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	/** Commits edited settings to {@link MicrovoxelConfig}, reloads chunks if needed, and returns to the parent screen. */
	public void saveAndClose() {
		TerrainSettings changed = draft.toTerrainSettings();
		if (!changed.equals(MicrovoxelConfig.terrain())) {
			MicrovoxelConfig.set(changed);
		}
		ViewSettings previousView = MicrovoxelConfig.view();
		ViewSettings drawn = draft.toViewSettings();
		if (!drawn.equals(previousView)) {
			MicrovoxelConfig.set(drawn);
			if (draft.requiresChunkReload(previousView) && minecraft != null && minecraft.level != null) {
				minecraft.levelRenderer.allChanged();
			}
		}
		if (minecraft != null) {
			minecraft.setScreen(parent);
		}
	}

	@Override
	public void onClose() {
		if (minecraft != null) {
			minecraft.setScreen(parent);
		}
	}

	/** Used by {@link dev.microvoxel.client.debug.SettingsProbe} to toggle all non-master boolean options. */
	public void flipTestOptions() {
		draft.flipNonMasterBooleans();
		rebuildListItems();
	}

	private void playClick() {
		if (minecraft != null) {
			minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
		}
	}

	private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static final class Rect {
		int x, y, w, h;

		void set(int x, int y, int w, int h) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		boolean contains(double mx, double my) {
			return isInside(mx, my, x, y, w, h);
		}

		int right() {
			return x + w;
		}

		int bottom() {
			return y + h;
		}
	}

	private static final class RowGeometry {
		final Rect controlRect = new Rect();
		final Rect sliderTrackRect = new Rect();
		final Rect resetRect = new Rect();
		int controlLeft;
		int valueRight;
		int valueWidth;
	}

	private record ListItem(int yOffset, int height, Kind kind, Component text, OptionId option, boolean indented, boolean warning) {
		enum Kind {
			BANNER,
			SECTION,
			OPTION
		}

		static ListItem banner(int yOffset, int height, Component text, boolean warning) {
			return new ListItem(yOffset, height, Kind.BANNER, text, null, false, warning);
		}

		static ListItem section(int yOffset, int height, Component text) {
			return new ListItem(yOffset, height, Kind.SECTION, text, null, false, false);
		}

		static ListItem option(int yOffset, int height, OptionId option, boolean indented) {
			return new ListItem(yOffset, height, Kind.OPTION, Component.empty(), option, indented, false);
		}
	}
}
