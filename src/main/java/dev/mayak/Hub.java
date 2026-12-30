package dev.mayak;
import java.util.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.configuration.file.*;
import org.bukkit.inventory.*;
import dev.mayak.Mayak.Panel;

final class Hub {
    final Mayak a;
    Hub(Mayak app){a=app;}
    YamlConfiguration cfg(){return a.cfg("rift");}
    final Set<UUID> editing=new HashSet<>();
    void notice(UUID id,String line){
        String k="news."+id;var list=a.data.getStringList(k);
        list.add(0,java.time.LocalDate.now()+" | "+line);if(list.size()>100)list.removeLast();
        a.data.set(k,list);a.save();Player p=Bukkit.getPlayer(id);if(p!=null)a.say(p,"§e✉ "+line+" §7/notifications");
    }
    void inbox(Player p,int page){
        String key="news."+p.getUniqueId();var rows=a.data.getStringList(key);
        Panel m=new Panel("Уведомления • "+rows.size(),54);
        for(int i=page*45;i<Math.min(rows.size(),page*45+45);i++){
            String line=rows.get(i);int index=i;
            m.button(i%45,Material.PAPER,"✉ "+(i+1),line+" | Нажмите, чтобы прочитать",()->{
                var current=a.data.getStringList(key);
                if(index<current.size()&&current.get(index).equals(line)){current.remove(index);a.data.set(key,current);a.save();p.sendMessage(line.replace("|","•"));}
                inbox(p,Math.min(page,Math.max(0,(current.size()-1)/45)));
            });
        }
        if(rows.isEmpty())m.button(22,Material.MAP,"Вы всё прочитали","",()->a.open(p,"menu",0));
        if(page>0)m.button(45,Material.ARROW,"←","",()->inbox(p,page-1));
        if((page+1)*45<rows.size())m.button(53,Material.ARROW,"→","",()->inbox(p,page+1));
        m.button(49,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    void discord(String event,String message){
        if(!cfg().getBoolean("discord.enabled")||!cfg().getStringList("discord.events").contains(event))return;
        String url=cfg().getString("discord.webhook","");
        if(!url.matches("https://discord[.]com/api/webhooks/[0-9]+/[a-zA-Z0-9_-]+"))return;
        String content=("[RiftCore • "+event+"] "+message).replaceAll("[\\p{Cntrl}]"," ").replace("\\","\\\\").replace("\"","\\\"");
        try{
            var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"allowed_mentions\":{\"parse\":[]},\"content\":\""+content+"\"}")).build();
            HttpClient.newHttpClient().sendAsync(request,HttpResponse.BodyHandlers.discarding()).whenComplete((res,err)->{
                if(err!=null||res.statusCode()>=400)a.getLogger().warning("Discord delivery failed: "+event);
            });
        }catch(Exception e){a.getLogger().warning("Discord configuration error");}
    }
    void monitor(Player p){
        if(!a.admin(p))return;
        Panel m=new Panel("Мониторинг",54);var rt=Runtime.getRuntime();String ms="—";
        try{ms=String.format(Locale.ROOT,"%.2f",Bukkit.getServer().getClass().getMethod("getAverageTickTime").invoke(Bukkit.getServer()));}catch(Exception ignored){}
        m.button(4,Material.CLOCK,"TPS "+a.tps+" • MSPT "+ms,"Память JVM "+((rt.totalMemory()-rt.freeMemory())>>20)+" / "+(rt.maxMemory()>>20)+" МБ | Нажмите для обновления",()->monitor(p));
        int i=9;for(World world:Bukkit.getWorlds()){
            if(i>=45)break;
            m.button(i++,Material.GRASS_BLOCK,world.getName(),"Игроки "+world.getPlayers().size()+" | Чанки "+world.getLoadedChunks().length+" | Сущности "+world.getEntities().size(),()->monitor(p));
        }
        m.button(49,Material.ARROW,"Администрирование","",()->a.adminPanel(p));a.show(p,m);
    }
    void controls(Player p,Panel m){
        m.button(1,Material.COMPARATOR,"Конфигурация","Модули и числовые параметры",()->config(p,0));
        m.button(2,Material.CLOCK,"Мониторинг","TPS, MSPT, память и миры",()->monitor(p));
        m.button(3,Material.NAME_TAG,"Привилегии","/j2k settings",()->{p.closeInventory();p.performCommand("j2k settings");});
        m.button(5,Material.BOOK,"Настройки сервера","Кланы, торговля и события",()->a.community.adminSettings(p));
        m.button(6,Material.PAINTING,"Изменить кнопку","Откройте нужное меню | Shift + ПКМ по постоянной кнопке",()->{
            if(!a.admin(p))return;
            p.closeInventory();editing.add(p.getUniqueId());a.say(p,"Shift + ПКМ по кнопке • 60 секунд");
            Bukkit.getScheduler().runTaskLater(a,()->editing.remove(p.getUniqueId()),1200);
        });
        m.button(7,Material.MAP,"Защита","Доступность флагов",()->a.claims.policy(p));
    }
    record Setting(String file,String path,int min,int max){}
    void config(Player p,int page){
        if(!a.admin(p))return;
        List<Setting> fields=new ArrayList<>();
        for(String k:List.of("claims","travel","economy","rewards","social","utilities","interface","chat","market"))fields.add(new Setting("config","modules."+k,0,0));
        for(String k:List.of("max-homes","afk-seconds","report-delay","clan-limit","warp-price","delay","starting-balance","salary","chat-radius"))
            fields.add(new Setting("config",k,k.equals("clan-limit")?1:0,k.equals("delay")?3600:1000000));
        for(String k:List.of("market.hours","market.lots","market.orders","market.expand","clans.cost"))fields.add(new Setting("rift",k,1,10000000));
        for(String k:a.cfg("rift").getConfigurationSection("buyback").getKeys(false))fields.add(new Setting("rift","buyback."+k,1,10000000));
        Panel m=new Panel("Редактор YAML",54);
        for(int i=page*45;i<Math.min(fields.size(),page*45+45);i++){
            var f=fields.get(i);var y=f.file.equals("config")?a.getConfig():cfg();boolean toggle=f.max==0;
            Object old=toggle?y.getBoolean(f.path,true):y.getInt(f.path);
            m.button(i%45,toggle?((Boolean)old?Material.LIME_DYE:Material.RED_DYE):Material.WRITABLE_BOOK,f.path,f.file+".yml • "+old+" | "+(toggle?"Переключить модуль":f.min+" … "+f.max+" • ввести число"),()->{
                if(!a.admin(p))return;
                if(toggle){change(p,f,old,!(Boolean)old);config(p,page);}
                else a.ask(p,"Новое значение "+f.path,v->{int n=Integer.parseInt(v);if(n<f.min||n>f.max)throw new IllegalArgumentException(f.min+" … "+f.max);change(p,f,old,n);config(p,page);});
            });
        }
        if(page>0)m.button(45,Material.ARROW,"←","",()->config(p,page-1));
        if((page+1)*45<fields.size())m.button(53,Material.ARROW,"→","",()->config(p,page+1));
        m.button(49,Material.ARROW,"Назад","",()->a.adminPanel(p));a.show(p,m);
    }
    void change(Player p,Setting f,Object old,Object value){
        if(!a.admin(p))return;
        var y=f.file.equals("config")?a.getConfig():cfg();
        if(!Objects.equals(y.get(f.path,old),old))throw new IllegalArgumentException("Значение изменено • обновите меню");
        y.set(f.path,value);try{y.save(new File(a.getDataFolder(),f.file+".yml"));}catch(IOException ex){y.set(f.path,old);throw new IllegalArgumentException(ex.toString());}
        a.audit(p,f.path+" = "+value);
    }
    final List<String> shortcuts=List.of("menu","profile","settings","orders","ah","shop","sell","events","notifications","top","clan","region","admin","mod","titles","donate","ni");
    void decorate(Player p,Panel m){
        if(m.design==null||m.editor)return;
        var section=cfg().getConfigurationSection("buttons."+m.design);if(section==null)return;
        var inv=m.inventory;var moves=new HashMap<Integer,Integer>();
        for(String key:section.getKeys(false)){
            if(!key.matches("[0-9]+"))continue;
            int slot=Integer.parseInt(key);if(!m.actions.containsKey(slot)||!m.fixed.contains(slot))continue;
            var item=inv.getItem(slot);if(item==null)continue;
            var path=section.getConfigurationSection(key);if(path==null)continue;
            var mat=Material.matchMaterial(path.getString("icon",""));
            if(mat!=null&&mat.isItem()&&!mat.isAir())item.setType(mat);
            var meta=item.getItemMeta();
            if(path.contains("title"))meta.setDisplayName(a.color(path.getString("title")));
            if(path.contains("hint"))meta.setLore(Arrays.stream(path.getString("hint").split("[|]")).map(a::color).toList());
            item.setItemMeta(meta);inv.setItem(slot,item);
            String cmd=path.getString("action","");
            if(shortcuts.contains(cmd)){m.right.remove(slot);m.actions.put(slot,()->{p.closeInventory();p.performCommand(cmd);});}
            int to=path.getInt("slot",slot);
            if(to!=slot&&to>=0&&to<inv.getSize()&&inv.getItem(to)==null&&!m.actions.containsKey(to)&&!moves.containsValue(to))moves.put(slot,to);
        }
        moves.forEach((slot,to)->{
            inv.setItem(to,inv.getItem(slot));inv.setItem(slot,null);m.actions.put(to,m.actions.remove(slot));
            if(m.right.containsKey(slot))m.right.put(to,m.right.remove(slot));m.original.put(to,slot);
        });
    }
    void buttonEditor(Player p,Panel source,int clicked){
        if(!a.admin(p))return;
        int slot=source.original.getOrDefault(clicked,clicked);
        if(source.design==null||!source.fixed.contains(slot)||!source.actions.containsKey(clicked)){
            a.say(p,"Эта кнопка динамическая или защищена. Для главного меню используйте /mayak edit");return;
        }
        String k="buttons."+source.design+"."+slot;Panel m=new Panel(source.design+" • "+slot);
        for(String field:List.of("title","hint","icon","slot")){
            int index=List.of("title","hint","icon","slot").indexOf(field);
            String label=List.of("Название","Описание • | новая строка","Материал • DIAMOND","Свободный слот с нуля").get(index);
            m.button(10+index*2,Material.WRITABLE_BOOK,label,cfg().getString(k+"."+field,"По умолчанию"),()->a.ask(p,label,v->{
                if(v.length()>160||v.isBlank())throw new IllegalArgumentException("1–160 символов");
                if(field.equals("icon")){var mat=Material.matchMaterial(v);if(mat==null||!mat.isItem()||mat.isAir())throw new IllegalArgumentException("Неверный предмет");}
                if(field.equals("slot")){
                    int dest=Integer.parseInt(v);
                    if(dest<0||dest>=source.inventory.getSize()||dest!=clicked&&source.inventory.getItem(dest)!=null)throw new IllegalArgumentException("Укажите пустой слот");
                    write(p,k+".slot",dest);
                }else write(p,k+"."+field,v);
            }));
        }
        m.button(20,Material.COMPASS,"Действие","Только безопасные переходы",()->{
            Panel choices=new Panel("Открывать раздел");int i=0;
            for(String cmd:shortcuts)choices.button(i++,Material.PAPER,"/"+cmd,"Права проверяются при открытии",()->write(p,k+".action",cmd));
            a.show(p,choices);
        });
        m.button(24,Material.RED_DYE,"Вернуть исходное","Сбросить изменения кнопки",()->write(p,k,null));a.show(p,m);
    }
    void write(Player p,String path,Object value){
        if(!a.admin(p))return;
        Object old=cfg().get(path);cfg().set(path,value);
        try{cfg().save(new File(a.getDataFolder(),"rift.yml"));}catch(IOException e){cfg().set(path,old);throw new IllegalArgumentException(e.toString());}
        a.audit(p,"button "+path);p.closeInventory();a.say(p,"Сохранено • откройте меню заново");
    }
}

