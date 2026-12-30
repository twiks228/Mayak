package dev.mayak;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.SkullMeta;
import dev.mayak.Mayak.Panel;

final class Community implements Listener {
    final Mayak a;
    Community(Mayak app){a=app;}
    String name(UUID id){return a.data.getString("names."+id,id.toString());}
    void inc(String key){a.data.set(key,a.data.getLong(key)+1);a.save();}
    void sync(Player p){
        String k=a.key(p);
        a.data.set(k+"kills",p.getStatistic(Statistic.PLAYER_KILLS));a.data.set(k+"deaths",p.getStatistic(Statistic.DEATHS));a.save();
    }
    double score(UUID id,int type){
        String k="user."+id+".";
        Player p=Bukkit.getPlayer(id);
        int kills=p==null?a.data.getInt(k+"kills"):p.getStatistic(Statistic.PLAYER_KILLS);
        int deaths=p==null?a.data.getInt(k+"deaths"):p.getStatistic(Statistic.DEATHS);
        return switch(type){case 0->kills;case 1->deaths;case 2->(double)kills/Math.max(1,deaths);default->a.rankBalance(id);};
    }
    String stats(UUID id){return "Убийства "+(int)score(id,0)+" • Смерти "+(int)score(id,1)+" | K/D "+String.format(Locale.ROOT,"%.2f",score(id,2))+" | Монеты "+(long)score(id,3);}
    void head(Panel m,int slot,UUID id,String lore,Runnable action){
        m.button(slot,Material.PLAYER_HEAD,name(id),lore,action);Player q=Bukkit.getPlayer(id);if(q==null)return;
        var item=m.inventory.getItem(slot);var meta=(SkullMeta)item.getItemMeta();meta.setOwningPlayer(q);item.setItemMeta(meta);
    }
    void profile(Player p,UUID id){
        Player q=Bukkit.getPlayer(id);if(q!=null&&!p.canSee(q))return;
        Panel m=new Panel("Профиль • "+name(id));m.design("profile",22,31);
        head(m,13,id,stats(id)+" | Клан • "+a.clans.name(a.clans.group(id))+(q==null?" | Не в сети":" | "+a.groupName(q)+" • "+q.getPing()+" ms"),()->profile(p,id));
        if(id.equals(p.getUniqueId()))m.button(20,Material.COMPARATOR,"Мои настройки","Запросы, переводы и интерфейс",()->settings(p));
        else if(q!=null){
            m.button(20,Material.FEATHER,"Сообщение","Ввести в чат",()->a.ask(p,"Текст",v->a.run(p,"msg",name(id),v)));
            m.button(24,Material.RED_DYE,"Пожаловаться","Выбрать категорию",()->a.reports.categories(p,id));
            if(a.admin(p))m.button(4,Material.IRON_AXE,"Модерация","Наблюдение и наказания",()->tools(p,id));
        }
        m.button(22,Material.GOLD_INGOT,"Рейтинг","Убийства, смерти, K/D, деньги",()->top(p,0,0));
        m.button(31,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    @EventHandler(ignoreCancelled=true) public void click(PlayerInteractEntityEvent e){
        if(e.getHand()==EquipmentSlot.HAND&&e.getRightClicked() instanceof Player q&&e.getPlayer().getInventory().getItemInMainHand().getType().isAir()&&e.getPlayer().hasPermission("mayak.use")&&a.cfg("community").getBoolean("right-click-profile",true))profile(e.getPlayer(),q.getUniqueId());
    }
    void top(Player p,int type,int page){
        var section=a.data.getConfigurationSection("names");if(section==null)return;
        List<UUID> ids=new ArrayList<>();Map<UUID,Double> values=new HashMap<>();
        for(String key:section.getKeys(false)){
            UUID id=UUID.fromString(key);var q=Bukkit.getPlayer(id);if(q!=null&&!p.canSee(q))continue;
            ids.add(id);values.put(id,score(id,type));
        }
        ids.sort(Comparator.comparingDouble((UUID id)->values.get(id)).reversed());
        Panel m=new Panel("Рейтинг • "+(page+1));
        for(int i=page*27;i<Math.min(ids.size(),page*27+27);i++){
            UUID id=ids.get(i);head(m,i%27,id,"№"+(i+1)+" | "+stats(id),()->profile(p,id));
        }
        for(int i=0;i<4;i++){int t=i;m.button(29+i,t==type?Material.EMERALD:Material.PAPER,List.of("Убийства","Смерти","K/D","Деньги").get(i),"По убыванию",()->top(p,t,0));}
        if(page>0)m.button(27,Material.ARROW,"←","",()->top(p,type,page-1));
        if(ids.size()>27*page+27)m.button(35,Material.ARROW,"→","",()->top(p,type,page+1));
        m.button(34,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    void settings(Player p){
        Panel m=new Panel("Личные настройки");m.design("settings",11,12,13,14,15,20,22,24,28,30,31,32,34);
        if(Bukkit.getPluginManager().isPluginEnabled("NexItems") && p.hasPermission("nexitems.catalog"))
            m.button(34,Material.AMETHYST_SHARD,"NexItems",a.english(p)?"Catalog and resource pack":"Каталог и ресурспак",()->{p.closeInventory();p.performCommand("ni");});
        m.button(28,Material.BELL,"Уведомления","",()->a.hub.inbox(p,0));m.button(30,Material.NAME_TAG,"Титулы","",()->{p.closeInventory();p.performCommand("titles");});if(a.donateEnabled())m.button(32,Material.GOLD_INGOT,"Сравнить привилегии","",()->{p.closeInventory();p.performCommand("donate");});
        String[] commands={"sidebar","tptoggle","paytoggle","tpauto","channel"};
        String[] labels={"Панель справа","Принимать телепорты","Принимать деньги","Автоприём друзей","Глобальный чат"};
        boolean[] states={a.visibleBoard(p),!a.flag(p,"blockTp"),!a.flag(p,"blockPay"),a.flag(p,"autoFriends"),a.flag(p,"global")};
        for(int i=0;i<5;i++){
            int t=i;m.button(11+i,states[i]?Material.LIME_DYE:Material.GRAY_DYE,labels[i],(states[i]?"Включено":"Выключено")+" | Нажмите для переключения",()->{
                if(t==4)a.run(p,"channel",states[t]?"local":"global");else a.run(p,commands[t]);settings(p);
            });
        }
        m.button(20,Material.BOOK,"Язык","Русский / English",()->a.run(p,"lang",a.english(p)?"ru":"en"));
        m.button(22,Material.CLOCK,"AFK","Переключить статус",()->a.run(p,"afk"));
        m.button(24,Material.FIREWORK_ROCKET,"События","Текущий прогресс и награды",()->events(p));
        m.button(31,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    void staff(Player p,int page){
        if(!a.admin(p))return;
        Panel m=new Panel("Модерация");m.design("moderation",28,29,30,31,32,33,34);var users=Bukkit.getOnlinePlayers().stream().filter(q->q!=p&&p.canSee(q)).toList();
        for(int i=page*27;i<Math.min(users.size(),page*27+27);i++){UUID id=users.get(i).getUniqueId();head(m,i%27,id,"Наблюдать, заморозить или наказать",()->tools(p,id));}
        if(page>0)m.button(27,Material.ARROW,"←","",()->staff(p,page-1));
        if(users.size()>page*27+27)m.button(35,Material.ARROW,"→","",()->staff(p,page+1));
        m.button(34,Material.COMPARATOR,"Параметры сервера","Числа, награды и интервалы",()->adminSettings(p));
        m.button(28,Material.BOOK,"Жалобы",a.reports.summary(p),()->a.reports.list(p,0,0));
        m.button(29,Material.MAP,"Защита","Глобальные флаги регионов",()->a.claims.policy(p));
        m.button(30,Material.SPYGLASS,"Закончить наблюдение","Вернуться к прежнему режиму",()->restore(p));
        m.button(31,Material.ARROW,"Админ-панель","",()->a.adminPanel(p));
        m.button(32,Material.GOLD_INGOT,"Статистика","Закрытые дела и наказания",()->staffStats(p,0));
        m.button(33,Material.FIREWORK_ROCKET,"События","Настройки запуска",()->events(p));
        a.show(p,m);
    }
    void adminSettings(Player p){
        if(!a.admin(p))return;
        Panel m=new Panel("Параметры сервера");var y=a.cfg("community");
        String[] keys={"events.goal","events.reward","events.duration-minutes","events.interval-minutes","clan.xp-per-minute","clan.upgrade","clan.slots-per-level","market.max-price","market.max-lots"};
        String[] titles={"Цель события","Награда в монетах","Длительность, мин","Пауза, мин","Опыт за минуту","Базовая цена уровня","Места за уровень","Лимит цены","Лотов на витрину"};
        for(int i=0;i<keys.length;i++){
            String k=keys[i];String title=titles[i];
            m.button(9+i,Material.WRITABLE_BOOK,title,"Сейчас • "+y.getLong(k)+" | Введите новое значение в чат",()->a.ask(p,title,v->{
                int max=switch(k){case "market.max-price","events.reward","clan.upgrade"->1000000000;case "clan.slots-per-level"->100;default->10000;};
                if(!a.admin(p)||y!=a.cfg("community"))return;long n=a.amount(v);if(n>max)throw new IllegalArgumentException("Максимум "+max);
                update(p,k,(int)n);
            }));
        }
        m.button(20,Material.CLOCK,"Автособытия","Сейчас • "+y.getBoolean("events.enabled")+" | Завершится текущий раунд",()->update(p,"events.enabled",!y.getBoolean("events.enabled")));
        m.button(22,Material.SHIELD,"Защита союзников","Сейчас • "+y.getBoolean("clan.protect-allies"),()->update(p,"clan.protect-allies",!y.getBoolean("clan.protect-allies")));
        m.button(24,Material.VILLAGER_SPAWN_EGG,"Торговцы","Создать жителя на месте",()->a.market.directory(p,0));
        m.button(31,Material.ARROW,"Назад","",()->staff(p,0));a.show(p,m);
    }
    void update(Player p,String key,Object value){
        if(!a.admin(p))return;var y=a.cfg("community");Object old=y.get(key);y.set(key,value);
        try{y.save(new java.io.File(a.getDataFolder(),"community.yml"));}
        catch(java.io.IOException e){y.set(key,old);throw new IllegalArgumentException(e.getMessage());}
        a.audit(p,"community "+key+" "+value);adminSettings(p);
    }
    void staffStats(Player p,int page){
        if(!a.admin(p))return;Panel m=new Panel("Работа персонала");
        var section=a.data.getConfigurationSection("staffStats");List<String> ids=section==null?List.of():new ArrayList<>(section.getKeys(false));
        for(int i=page*27;i<Math.min(ids.size(),page*27+27);i++){
            UUID id=UUID.fromString(ids.get(i));String k="staffStats."+id+".";
            head(m,i%27,id,"Закрыто "+a.data.getLong(k+"closed")+" | Наказаний "+a.data.getLong(k+"actions"),()->profile(p,id));
        }
        if(page>0)m.button(27,Material.ARROW,"←","",()->staffStats(p,page-1));
        if(ids.size()>page*27+27)m.button(35,Material.ARROW,"→","",()->staffStats(p,page+1));
        m.button(31,Material.ARROW,"Назад","",()->staff(p,0));a.show(p,m);
    }
    void restore(Player p){
        String k=a.key(p)+"observe.";if(!a.data.contains(k+"mode"))return;
        if(p.getGameMode()==GameMode.SPECTATOR)p.setSpectatorTarget(null);p.setGameMode(GameMode.valueOf(a.data.getString(k+"mode")));
        Location l=a.data.getLocation(k+"loc");if(l!=null&&l.isWorldLoaded())p.teleport(l);
        a.data.set(a.key(p)+"observe",null);a.save();
    }
    void tools(Player p,UUID id){
        if(!a.admin(p)||p.getUniqueId().equals(id))return;Panel m=new Panel("Проверка • "+name(id));
        m.button(10,Material.SPYGLASS,"Наблюдение","Камера игрока | Выход через /mod",()->{
            Player q=Bukkit.getPlayer(id);if(!a.admin(p)||q==null||q==p||a.fighting(p))return;
            String k=a.key(p)+"observe.";p.closeInventory();
            if(!a.data.contains(k+"mode")){a.data.set(k+"mode",p.getGameMode().name());a.data.set(k+"loc",p.getLocation());a.save();}
            p.setGameMode(GameMode.SPECTATOR);if(p.teleport(q)&&p.getGameMode()==GameMode.SPECTATOR)p.setSpectatorTarget(q);a.audit(p,"observe "+id);
        });
        m.button(12,Material.ICE,"Заморозка","Переключить",()->a.run(p,"freeze",name(id)));
        m.button(14,Material.BOOK,"История","Предыдущие наказания",()->a.run(p,"history",name(id)));
        m.button(16,Material.CHEST,"Инвентарь","Просмотр",()->a.run(p,"invsee",name(id)));
        int slot=19;
        for(String code:a.cfg("community").getConfigurationSection("sanctions").getKeys(false)){
            if(slot>25)break;
            String base="sanctions."+code+".",reason=a.cfg("community").getString(base+"reason",code),cmd=a.cfg("community").getString(base+"command","");
            if(!Set.of("tempmute","tempban").contains(cmd))continue;
            List<Integer> steps=a.cfg("community").getIntegerList(base+"minutes");if(steps.isEmpty())continue;
            String key="violations."+id+"."+code;int count=a.data.getInt(key),minutes=steps.get(Math.min(count,steps.size()-1));if(minutes<1)continue;
            m.button(slot++,Material.IRON_AXE,reason,cmd+" • "+minutes+" мин | Нарушение №"+(count+1)+" | Потребуется подтверждение",()->{
                if(!a.admin(p))return;Panel confirm=new Panel(name(id)+" • "+minutes+" мин");
                confirm.button(12,Material.RED_CONCRETE,"Применить",reason+" | "+cmd,()->{
                    var q=Bukkit.getPlayer(id);
                    if(!a.admin(p)||q==null||a.admin(q)||count!=a.data.getInt(key)||a.data.getLong(a.key(q)+(cmd.equals("tempban")?"ban":"mute"))>a.now()+minutes*60000L)throw new IllegalArgumentException("Игрок недоступен или история изменилась");
                    a.staff(p,cmd,new String[]{q.getName(),""+minutes,reason});inc(key);staff(p,0);
                });
                confirm.button(14,Material.ARROW,"Отмена","",()->tools(p,id));a.show(p,confirm);
            });
        }
        m.button(31,Material.ARROW,"Назад","",()->staff(p,0));a.show(p,m);
    }
    long until(){return a.data.getLong("event.until")-a.now();}
    void start(){
        var y=a.cfg("community");
        int duration=Math.max(1,y.getInt("events.duration-minutes",10));
        a.data.set("event.until",a.now()+duration*60000L);a.data.set("event.next",a.now()+(duration+Math.max(1,y.getInt("events.interval-minutes",60)))*60000L);
        a.data.set("event.goal",Math.max(1,y.getInt("events.goal",10)));a.data.set("event.reward",Math.max(0,y.getLong("events.reward",500)));a.data.set("event.progress",null);a.data.set("event.kind",a.data.getString("event.kind","fish").equals("fish")?"hunt":"fish");
        a.hub.discord("event",goal());a.save();for(var p:Bukkit.getOnlinePlayers())a.say(p,"§6Событие • "+goal()+" • /events");
    }
    String goal(){return a.data.getString("event.kind","").equals("hunt")?"Победите монстров":"Поймайте рыбу";}
    void tick(){
        var y=a.cfg("community");
        if(y.getBoolean("events.enabled",true)&&until()<=0&&a.now()>=a.data.getLong("event.next")&&!Bukkit.getOnlinePlayers().isEmpty())start();
        for(Player p:Bukkit.getOnlinePlayers())if(!a.admin(p)&&a.data.contains(a.key(p)+"observe.mode"))restore(p);
    }
    void events(Player p){
        Panel m=new Panel("События");m.design("events",13,22,31);var y=a.cfg("community");
        m.button(13,Material.FIREWORK_ROCKET,until()>0?goal():"Ожидание", "Прогресс "+a.data.getInt("event.progress."+p.getUniqueId())+" / "+a.data.getInt("event.goal",10)+" | Награда "+a.data.getLong("event.reward",500)+" монет | "+(until()>0?"Осталось "+(until()/1000)+" с":"Следующий запуск через "+Math.max(0,(a.data.getLong("event.next")-a.now())/60000)+" мин")+" | Нажмите для обновления",()->events(p));
        if(a.admin(p))m.button(22,Material.CLOCK,"Начать сейчас","Только если нет активного события",()->{if(a.admin(p)&&until()<=0)start();events(p);});
        m.button(31,Material.ARROW,"Назад","",()->settings(p));a.show(p,m);
    }
    void score(Player p,String kind){
        if(p==null||until()<=0||!kind.equals(a.data.getString("event.kind"))||p.getGameMode()!=GameMode.SURVIVAL||!a.enabled("economy"))return;
        int goal=Math.max(1,a.data.getInt("event.goal",10));String k="event.progress."+p.getUniqueId();
        int n=a.data.getInt(k);if(n>=goal)return;
        if(n+1==goal){
            long reward=Math.max(0,a.data.getLong("event.reward",500));a.adjust(p,"coins",reward,"Событие");a.say(p,"§a+ "+reward+" монет");a.clans.xp(p,10);String c=a.clans.group(p.getUniqueId());if(!c.isBlank())inc(a.clans.root(c)+"wins");a.hub.notice(p.getUniqueId(),"Награда события +"+reward);
        }
        inc(k);
    }
    @EventHandler public void kill(EntityDeathEvent e){if(e.getEntity() instanceof Monster)score(e.getEntity().getKiller(),"hunt");}
    @EventHandler(ignoreCancelled=true,priority=EventPriority.MONITOR) public void fish(PlayerFishEvent e){if(e.getState()==PlayerFishEvent.State.CAUGHT_FISH)score(e.getPlayer(),"fish");}
}
