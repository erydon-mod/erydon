package com.oliver.erydon.migration;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.CopingDesign;
import com.oliver.erydon.item.ErydonBlockCategories;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.lang.reflect.Proxy;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Exercises REI's actual mixed-in search cache without its GUI or renderer. */
public final class ReiSearchLaunchChecks {
    private ReiSearchLaunchChecks() { }
    public static void run() throws Exception {
        // REI's search class creates a tooltip context before calling cacheData.
        // Supply that GUI-only dependency without starting a graphics client.
        Class<?> contextType=Class.forName("me.shedaniel.rei.api.client.gui.widgets.TooltipContext");
        Object context=Proxy.newProxyInstance(contextType.getClassLoader(),new Class[]{contextType},
                (proxy,method,args) -> method.getName().equals("isSearch") ? true : null);
        Class<?> functionType=Class.forName("org.apache.commons.lang3.function.TriFunction");
        Object provider=Proxy.newProxyInstance(functionType.getClassLoader(),new Class[]{functionType},
                (proxy,method,args) -> context);
        Class.forName("me.shedaniel.rei.impl.ClientInternals").getMethod("attachInstance",Object.class,String.class)
                .invoke(null,provider,"tooltipContextProvider");
        Class<?> entryType=Class.forName("me.shedaniel.rei.api.common.entry.EntryStack");
        Class<?> textType=Class.forName("me.shedaniel.rei.impl.client.search.argument.type.TextArgumentType");
        Object search=textType.getConstructor().newInstance();
        var cache=textType.getMethod("cacheData",entryType);
        var language=JsonParser.parseReader(new InputStreamReader(
                ReiSearchLaunchChecks.class.getResourceAsStream("/assets/erydon/lang/en_us.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        int full=0,copings=0,standard=0,checked=0,georgianArches=0,tiled=0,ektabrons=0,pilasters=0;
        int gothicWindows=0,standardGothicWindows=0;
        int casements=0,traceryWalls=0,carvedStone=0;
        int archLayers=0,standardArchLayers=0;
        int slopeLayers=0,standardSlopeLayers=0,tiledSlopeLayers=0;
        var copingDesigns=new java.util.EnumMap<CopingDesign,Integer>(CopingDesign.class);
        for(var name:language.entrySet()) {
            if(!name.getKey().startsWith("block.erydon.")) continue;
            String path=name.getKey().substring("block.erydon.".length());
            Identifier id=new Identifier("erydon",path);
            if(!Registries.ITEM.containsId(id)) Registry.register(Registries.ITEM,id,new Item(new Item.Settings()));
            ItemStack stack=Registries.ITEM.get(id).getDefaultStack();
            Object entry=Proxy.newProxyInstance(entryType.getClassLoader(),new Class[]{entryType},(proxy,method,args) -> switch(method.getName()) {
                case "getValue" -> stack;
                case "asFormattedText" -> Text.literal(name.getValue().getAsString());
                case "getIdentifier" -> id;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy==args[0];
                case "toString" -> id.toString();
                default -> null;
            });
            String indexed=(String)cache.invoke(search,entry);
            if(!indexed.contains("erydon")) throw new AssertionError("REI misses ERYDON keyword: "+path);
            if(path.endsWith("_block")) {
                if(!indexed.contains("full block")) throw new AssertionError("REI misses full-block aliases: "+path);
                full++;
            } else if(CopingDesign.fromBlockPath(path)!=null) {
                CopingDesign design=CopingDesign.fromBlockPath(path);
                if(!indexed.contains("coping") || !indexed.contains("wall cap") || !indexed.contains("georgian")
                        || indexed.contains("full block")) throw new AssertionError("Wrong coping search classification: "+path);
                if(design==CopingDesign.GEORGIAN_GRAND && (!indexed.contains("grand coping") || !indexed.contains("large coping")))
                    throw new AssertionError("REI misses Grand/large coping aliases: "+path);
                copingDesigns.merge(design,1,Integer::sum);
                copings++;
            }
            boolean standardFinish=ErydonBlockCategories.isStandardFinish(path);
            for(String term:java.util.List.of("polished","honed","mirror")) {
                if(indexed.contains(term)!=standardFinish) throw new AssertionError("Wrong REI standard-finish search: "+path+" / "+term);
            }
            if(standardFinish) standard++;
            if(path.endsWith("_arch_georgian")) georgianArches++;
            if(path.contains("_arch_layer_")) {
                if(!language.has(name.getKey().replace("_arch_layer_", "_arch_"))
                        || !ErydonBlockCategories.isArch(path) || !ErydonBlockCategories.isLayer(path)
                        || !indexed.contains("arch layer") || !indexed.contains("thin arch")
                        || indexed.contains("full block"))
                    throw new AssertionError("Wrong Arch Layer search classification: "+path);
                if(standardFinish) standardArchLayers++;
                archLayers++;
            }
            if(path.endsWith("_wall_gothic")) {
                if (!ErydonBlockCategories.isWall(path) || !indexed.contains("tracery") || !indexed.contains("quatrefoil"))
                    throw new AssertionError("Wrong Gothic wall search terms for "+path);
                traceryWalls++;
            }
            if(path.endsWith("_window_modern") || path.endsWith("_window_romanesque") || path.endsWith("_window_byzantine")) {
                if (!ErydonBlockCategories.isWindow(path) || !indexed.contains("casement") || !indexed.contains("crystal"))
                    throw new AssertionError("Wrong casement search terms for "+path);
                casements++;
            }
            if(path.endsWith("_cornice_romanesque") || path.endsWith("_surround_romanesque")
                    || path.endsWith("_alcove_romanesque") || path.endsWith("_alcove_byzantine")) carvedStone++;
            if(path.endsWith("_window_gothic")) {
                if(!indexed.contains("tracery") || !indexed.contains("lancet") || indexed.contains("full block"))
                    throw new AssertionError("Wrong Gothic Window search classification: "+path);
                gothicWindows++;
                if(standardFinish) standardGothicWindows++;
            }
            if(path.endsWith("_ektabron")) ektabrons++;
            if(path.endsWith("_slope_vertical_layer")) {
                String sourceKey=name.getKey().substring(0,name.getKey().length()-"_layer".length());
                if(!language.has(sourceKey) || !ErydonBlockCategories.isLayer(path) || !ErydonBlockCategories.isSlope(path)
                        || !indexed.contains("vertical slope layer") || !indexed.contains("diagonal layer")
                        || indexed.contains("full block"))
                    throw new AssertionError("Wrong Vertical Slope Layer search classification: "+path);
                if(standardFinish) standardSlopeLayers++;
                if(path.contains("_tiled_")) tiledSlopeLayers++;
                slopeLayers++;
            }
            if(path.contains("_tiled_")) {
                if(!indexed.contains("tiled") || !indexed.contains("grout"))
                    throw new AssertionError("REI misses Tiled search terms: "+path);
                tiled++;
            }
            if(path.contains("pilaster")) {
                if(!indexed.contains("pilaster") && !indexed.contains("half-round") && !indexed.contains("half round"))
                    throw new AssertionError("REI misses Circular Pilaster search terms: "+path);
                pilasters++;
            }
            checked++;
        }
        int expectedStockTiled = 54 * 19;
        // Ektabron adds one plain and one aged pedestal for every stone material.
        int expectedEktabrons = 54;
        int expectedPilasters = 54; // 27 standard, 27 aged
        int expectedSlopeLayers = 486;
        int expectedStandardSlopeLayers = 27;
        int expectedTiledSlopeLayers = 54;
        int expectedGothicWindows = 27 * 3;
        int expectedStandardArchLayers = 27 * 4;
        int expectedArchLayers = expectedStandardArchLayers * 6;
        int newCasements=3*27*3, newWalls=27*3, newCarvings=2*27*6+2*27*2;
        if(casements!=newCasements || traceryWalls!=newWalls || carvedStone!=newCarvings
                || full!=440+54 || copings!=270 || standard!=1440+27+27+27+27+expectedStandardSlopeLayers+27+expectedStandardArchLayers+8*27
                || checked!=9698+162+135+expectedStockTiled+expectedEktabrons+expectedPilasters+expectedSlopeLayers+expectedGothicWindows+expectedArchLayers+newCasements+newWalls+newCarvings
                || archLayers!=expectedArchLayers || standardArchLayers!=expectedStandardArchLayers
                || gothicWindows!=expectedGothicWindows || standardGothicWindows!=27
                || georgianArches!=162 || tiled!=expectedStockTiled+expectedTiledSlopeLayers
                || ektabrons!=expectedEktabrons || pilasters!=expectedPilasters
                || slopeLayers!=expectedSlopeLayers || standardSlopeLayers!=expectedStandardSlopeLayers
                || tiledSlopeLayers!=expectedTiledSlopeLayers
                || java.util.Arrays.stream(CopingDesign.values()).anyMatch(design -> !Integer.valueOf(135).equals(copingDesigns.get(design))))
            throw new AssertionError("Incomplete REI catalogue check: full="+full+" coping="+copings+" standard="+standard
                    +" archLayers="+archLayers+" standardArchLayers="+standardArchLayers
                    +" gothicWindows="+gothicWindows+" standardGothicWindows="+standardGothicWindows
                    +" catalogue="+checked+" georgianArches="+georgianArches+" tiled="+tiled+" ektabrons="+ektabrons
                    +" pilasters="+pilasters+" slopeLayers="+slopeLayers+" standardSlopeLayers="+standardSlopeLayers
                    +" tiledSlopeLayers="+tiledSlopeLayers+" copingDesigns="+copingDesigns);
        System.out.println("ERYDON_REI_SEARCH_OK: "+checked+" catalogue items, "+full+" full blocks, "+copings
                +" copings, "+standard+" standard-finish items through actual REI cacheData");
        ReiFullBlockSearchLaunchChecks.run();
    }
}
