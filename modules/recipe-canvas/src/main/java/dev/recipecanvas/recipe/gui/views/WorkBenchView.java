package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.data.RawRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.gui.canvas.MissingRecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditor;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.vfyjxf.taffy.style.AlignContent;
import lombok.Getter;
import net.minecraft.network.chat.Component;

public class WorkBenchView extends View {
    private final NavigationView navigationView;
    private final UIElement canvasStack;
    private final RecipeCanvasViewport canvasViewport;
    private final PropertiesView overview;
    private boolean compact;
    private boolean inspectorHidden;
    private boolean drawerOpen;
    @Getter
    private RecipeCanvas<?> canvas;
    public WorkBenchView(NavigationView session) {
        super("recipe_canvas.workspace",Icons.FILE);
        this.navigationView=session;
        canvasStack=RecipeEditorUi.column().layout(space -> space.gapAll(3)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).minWidth(0));
        canvasViewport=new RecipeCanvasViewport(canvasStack);
        overview=new PropertiesView(session,this);
        session.addListener(NavigationView.SAVE_CANVAS,()->{ if(canvas!=null) canvas.save(); });
        session.addListener(NavigationView.LOAD_CANVAS,this::loadCanvas);
        session.addListener(NavigationView.SLOT_SELECTION_CHANGED,overview::refresh);
        addChild(RecipeEditorUi.row().layout(box->box.widthPercent(100).heightPercent(100).gapAll(5).minWidth(0))
                .addChildren(canvasViewport,overview));
        loadCanvas();
    }
    public RecipeEntry getSelectedEntry() { return navigationView.getSelectedEntry(); }
    public void toggleInspector() {
        if (compact) drawerOpen = !drawerOpen;
        else inspectorHidden = !inspectorHidden;
        arrangeInspector();
    }

    public boolean dismissInspector() {
        if (compact && drawerOpen) {
            drawerOpen = false;
            arrangeInspector();
            return true;
        }
        if (inspectorVisible() && navigationView.getSlotSelection().kind() != dev.recipecanvas.recipe.gui.editor.SlotSelection.Kind.RECIPE) {
            navigationView.selectRecipe();
            return true;
        }
        return false;
    }

    public boolean inspectorVisible() {
        return getSelectedEntry() != null && getSelectedEntry().getOperation() != RecipeOperation.REMOVE
                && (compact ? drawerOpen : !inspectorHidden);
    }

    void inspectSlot() {
        if (compact) drawerOpen = true;
        else inspectorHidden = false;
        overview.refresh();
        arrangeInspector();
    }

    private void arrangeInspector() {
        boolean visible = inspectorVisible();
        overview.setDisplay(visible);
        overview.layout(layout -> {
            if (compact) layout.widthPercent(100);
            else layout.width(228);
        });
        canvasViewport.setDisplay(!compact || !visible);
        canvasViewport.resetScroll();
    }

    @Override protected void onLayoutChanged() {
        super.onLayoutChanged();
        if (getSizeWidth() <= 0 || compact == (getSizeWidth() < 536)) return;
        compact = !compact;
        drawerOpen = false;
        arrangeInspector();
    }

    private void loadCanvas() {
        if (canvas == null || canvas.getEntry() != getSelectedEntry()) drawerOpen = false;
        arrangeInspector();
        var entry = getSelectedEntry();
        var previous = canvas;
        var next = entry == null || entry.getOperation() == RecipeOperation.REMOVE ? null
                : createCanvas(navigationView, entry, previous != null && previous.getEntry() == entry ? previous : null);
        canvasStack.clearAllChildren();
        canvas = next;
        if (entry == null) {
            canvasStack.layout(layout -> layout.justifyContent(AlignContent.CENTER));
            canvasStack.addChild(RecipeEditorUi.label(Component.literal("从左侧选择配方，或新建配方"))
                    .layout(layout -> layout.alignSelf(dev.vfyjxf.taffy.style.AlignItems.CENTER)));
            refreshOverview();
            return;
        }
        if (entry.getOperation() == RecipeOperation.REMOVE) {
            canvasStack.layout(layout -> layout.justifyContent(AlignContent.CENTER).gapAll(6));
            var target = RecipeEditorUi.label(RecipeEditorUi.removalName(entry));
            var targetRow = RecipeEditorUi.row().layout(layout -> layout.gapAll(6).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
            var icon = RecipeEditorUi.removalIcon(entry);
            if (icon != null) targetRow.addChild(new UIElement().setId("workbench_recipe_canvas_removal_item")
                    .layout(layout -> layout.width(18).height(18)).style(style -> style.backgroundTexture(icon)));
            targetRow.style(style -> style.tooltips(Component.literal(entry.getRemovalMode().label())));
            canvasStack.addChildren(RecipeEditorUi.sectionTitle("删除配方"),
                    targetRow.addChild(target),
                    dev.recipecanvas.client.WorkbenchTheme.button("修改删除条件", () -> navigationView.editRemoval(entry))
                            .setId("workbench_recipe_edit_removal"));
            refreshOverview();
            return;
        }
        canvasStack.layout(layout -> layout.justifyContent(
                canvas.alignToTop()
                        ? AlignContent.FLEX_START : AlignContent.CENTER).gapAll(0));
        canvasStack.addChild(canvas);
        refreshOverview();
    }

    private void refreshOverview() {
        overview.refresh();
        if (getModularUI() != null && getModularUI().ui.rootElement instanceof RecipeEditor editor)
            editor.applyWorkbenchTheme(this);
    }

    void editSlot(dev.recipecanvas.recipe.gui.editor.SlotSelection selection) {
        if (canvas != null && getModularUI() != null) RecipeSlotDialog.open(this, navigationView, selection);
    }

    static RecipeCanvas<?> createCanvas(NavigationView navigation, RecipeEntry entry, RecipeCanvas<?> source) {
        RecipeCanvas<?> next = entry.getData() instanceof RawRecipeData
                ? new MissingRecipeCanvas(navigation, entry)
                : RecipeEditorTypes.require(entry.getType()).canvasSupplier().apply(navigation, entry);
        if (next == null) throw new IllegalStateException("无法创建配方画布：" + entry.getType());
        boolean sameType = source != null && source.getClass() == next.getClass() && source.getCanvasType().equals(entry.getType());
        if (sameType) next.copyViewState(source);
        next.initVisualState();
        next.load();
        if (sameType) next.copyPreviewState(source);
        return next;
    }
}
