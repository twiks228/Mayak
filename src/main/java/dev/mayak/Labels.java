package dev.mayak;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.bukkit.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

final class Labels {
    private static final Properties words=new Properties();
    static void load(JavaPlugin plugin){
        File file=new File(plugin.getDataFolder(),"labels.properties");
        if(!file.exists())plugin.saveResource(file.getName(),false);
        try(var in=new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8)){
            words.clear();words.load(in);
        }catch(IOException ex){plugin.getLogger().warning(ex.getMessage());}
    }
    static String translate(String text){
        String visible=ChatColor.stripColor(text);
        if(visible==null||visible.isBlank())return text;
        String raw=visible.split(" • ",2)[0].trim();
        if(raw.isBlank()||!words.containsKey(raw))return text;
        return text.replace(raw,words.getProperty(raw));
    }
    static Inventory localize(InventoryHolder owner,Inventory old,String title,Set<Integer> buttons,boolean en){
        String heading=en?translate(title):title;
        Inventory inv=old;
        if(!heading.equals(title)){
            inv=Bukkit.createInventory(owner,old.getSize(),heading);
            inv.setContents(old.getContents());
        }
        for(int slot:buttons){
            ItemStack item=inv.getItem(slot);
            if(item==null||!item.hasItemMeta())continue;
            var meta=item.getItemMeta();
            if(en&&meta.hasDisplayName())meta.setDisplayName(translate(meta.getDisplayName()));
            var lore=meta.getLore();
            if(lore==null||lore.stream().allMatch(line->ChatColor.stripColor(line).isBlank()))
                meta.setLore(List.of(en?"§7Click to select":"§7Нажмите для выбора"));
            else if(en)meta.setLore(lore.stream().map(Labels::translate).toList());
            item.setItemMeta(meta);
            inv.setItem(slot,item);
        }
        return inv;
    }
}
