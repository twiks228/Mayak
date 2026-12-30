package dev.mayak;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import dev.mayak.Mayak.Panel;

final class Clans {
    final Mayak app;
    Clans(Mayak app){this.app=app;}
    String group(UUID id){return app.data.getString("membership."+id,"");}
    String name(String c){return app.data.getString("clans."+c+".name","");}
    String owner(String c){return app.data.getString("clans."+c+".owner","");}
    String player(String id){return app.data.getString("names."+id,id);}
    List<String> members(String c){return app.data.getStringList("clans."+c+".members");}
    void check(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    String root(String c){return "clans."+c+".";}
    int role(String c,UUID id){
        if(c.isEmpty()||!group(id).equals(c))return -1;
        return owner(c).equals(id.toString())?3:app.data.getInt(root(c)+"roles."+id);
    }
    int level(String c){return app.data.getInt(root(c)+"level",1);}
    int capacity(String c){return 2*app.data.getInt(root(c)+"slots")+app.getConfig().getInt("clan-limit",20)+(level(c)-1)*app.cfg("community").getInt("clan.slots-per-level",2);}
    String rank(int r){return switch(r){case 3->"Лидер";case 2->"Заместитель";case 1->"Офицер";default->"Участник";};}
    boolean allied(String c,String d){return !c.isEmpty()&&!d.isEmpty()&&(c.equals(d)||app.data.getBoolean(root(c)+"allies."+d)&&app.data.getBoolean(root(d)+"allies."+c));}
    String badge(String c){
        if(c.isEmpty()||!app.data.contains(root(c)+"symbol"))return "";
        return app.color(app.data.getString(root(c)+"color","&b")+app.data.getString(root(c)+"symbol")+" "+name(c)+" &r");
    }
    void emblem(Player p,String c){
        require(p,c,3);Panel m=new Panel("Герб • "+name(c));int i=10;
        for(String symbol:List.of("◆","✦","♛","⚔","★","☀","☯")){
            m.button(i++,Material.WHITE_BANNER,symbol,"Выберите символ",()->{
                require(p,c,3);app.data.set(root(c)+"symbol",symbol);app.save();emblem(p,c);
            });
        }
        i=19;for(String color:List.of("&b","&6","&a","&d","&c","&9","&f")){
            m.button(i++,Material.GLOW_INK_SAC,app.color(color+"◆ "+name(c)),"Выберите цвет",()->{
                require(p,c,3);app.data.set(root(c)+"color",color);app.save();emblem(p,c);
            });
        }
        m.button(4,Material.NAME_TAG,badge(c)+" "+p.getName(),"Предпросмотр",()->{});
        m.button(30,Material.RED_DYE,"Убрать герб","",()->{require(p,c,3);app.data.set(root(c)+"symbol",null);app.save();menu(p);});
        m.button(32,Material.ARROW,"Назад","",()->menu(p));app.show(p,m);
    }
    long bonus(Player p,long amount){
        String c=group(p.getUniqueId());return c.isEmpty()?amount:amount+amount*app.data.getInt(root(c)+"income")/10;
    }
    void upgrades(Player p,String c){
        require(p,c,0);String k=root(c);Panel m=new Panel("Развитие • "+app.data.getLong(k+"bank"));
        int i=10;
        for(String upgrade:List.of("slots","land","experience","income")){
            int l=app.data.getInt(k+upgrade);long cost=Math.clamp(app.cfg("rift").getLong("clans.cost",5000),1,100000000)*(l+1);
            String name=switch(upgrade){case "slots"->"+2 места";case "land"->"Радиус базы +2 блока";case "income"->"+10% к зарплате";default->"+20% к опыту";};
            m.button(i,Material.EXPERIENCE_BOTTLE,name,l+" / 5 | Купить за "+cost+" из казны | Лидер и заместитель",()->{
                require(p,c,2);long bank=app.data.getLong(k+"bank");
                check(l<5&&app.data.getInt(k+upgrade)==l&&bank>=cost,"Недостаточно денег или достигнут предел");
                if(upgrade.equals("land"))check(app.claims.expandClan(c),"Нет кланового региона или расширению мешает граница");
                app.data.set(k+"bank",bank-cost);app.data.set(k+upgrade,l+1);
                app.append(k+"ledger",p.getName()+" • "+name+" −"+cost);upgrades(p,c);
            });i+=2;
        }
        m.button(31,Material.ARROW,"Клан","",()->menu(p));app.show(p,m);
    }
    void rating(Player p,int type,int page){
        var section=app.data.getConfigurationSection("clans");var list=section==null?new ArrayList<String>():new ArrayList<>(section.getKeys(false));
        String sort=List.of("activity","level","bank","wins").get(type);
        list.sort(Comparator.comparingLong((String c)->app.data.getLong(root(c)+sort,type==1?1:0)).reversed());
        Panel m=new Panel("Рейтинг кланов");
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++){
            String c=list.get(i),k=root(c);
            m.button(i%27,Material.WHITE_BANNER,"№"+(i+1)+" "+(badge(c).isEmpty()?name(c):badge(c)),"Активность "+app.data.getLong(k+"activity")+" мин | Уровень "+level(c)+" | Казна "+app.data.getLong(k+"bank")+" | Победы в событиях "+app.data.getLong(k+"wins"),()->{});
        }
        for(int i=0;i<4;i++){int index=i;m.button(29+i,index==type?Material.EMERALD:Material.PAPER,List.of("Активность","Уровень","Казна","Победы").get(i),"Сортировка",()->rating(p,index,0));}
        if(page>0)m.button(27,Material.ARROW,"←","",()->rating(p,type,page-1));
        if((page+1)*27<list.size())m.button(35,Material.ARROW,"→","",()->rating(p,type,page+1));
        m.button(34,Material.ARROW,"Кланы","",()->menu(p));app.show(p,m);
    }
    void xp(Player p,int amount){
        String c=group(p.getUniqueId());if(c.isEmpty()||amount<=0)return;
        String k=root(c)+"xp";int extra=app.data.getInt(k+"Fraction")+amount*app.data.getInt(root(c)+"experience");amount+=extra/5;app.data.set(k+"Fraction",extra%5);app.data.set(k,Math.addExact(app.data.getLong(k),amount));app.save();
    }
    void require(Player p,String c,int r){check(p.isOnline()&&p.hasPermission("mayak.use")&&p.hasPermission("mayak.feature.clan")&&role(c,p.getUniqueId())>=r,"Недостаточно прав в клане");}
    void roster(Player p,String c,int page){
        require(p,c,0);Panel m=new Panel("Состав • "+name(c));var ids=members(c);
        for(int i=page*27;i<Math.min(ids.size(),page*27+27);i++){
            UUID id=UUID.fromString(ids.get(i));int r=role(c,id);
            m.button(i%27,Material.PLAYER_HEAD,player(id.toString()),rank(r)+" | Лидер может изменить роль",()->{
                require(p,c,0);
                if(role(c,p.getUniqueId())!=3||r==3){app.community.profile(p,id);return;}
                Panel pick=new Panel(player(id.toString()));
                for(int v=0;v<=2;v++){int next=v;pick.button(11+v*2,Material.NAME_TAG,rank(v),switch(v){case 2->"База, дипломатия, улучшения";case 1->"Приглашения и строительство";default->"База, чат и пополнение казны";},()->{
                    require(p,c,3);check(role(c,id)==r,"Состав изменился");
                    app.data.set(root(c)+"roles."+id,next);app.audit(p,"clan role "+c+" "+id+" "+next);roster(p,c,page);
                });}
                pick.button(31,Material.ARROW,"Назад","",()->roster(p,c,page));app.show(p,pick);
            });
        }
        if(page>0)m.button(27,Material.ARROW,"←","",()->roster(p,c,page-1));
        if(ids.size()>27*page+27)m.button(35,Material.ARROW,"→","",()->roster(p,c,page+1));
        m.button(31,Material.WHITE_BANNER,"Клан","",()->menu(p));app.show(p,m);
    }
    void diplomacy(Player p,String c,int page){
        require(p,c,0);Panel m=new Panel("Дипломатия");var list=new ArrayList<>(app.data.getConfigurationSection("clans").getKeys(false));list.remove(c);
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++){
            String d=list.get(i),a=root(c)+"allies."+d,b=root(d)+"allies."+c;
            boolean ours=app.data.getBoolean(a),theirs=app.data.getBoolean(b);
            String token=app.data.getString(root(d)+"token");
            m.button(i%27,ours&&theirs?Material.EMERALD:Material.PAPER,name(d),ours?(theirs?"Союз • нажмите для разрыва":"Отозвать предложение"):theirs?"Принять предложение":"Предложить союз | Союзники не наносят друг другу урон",()->{
                require(p,c,2);check(Objects.equals(token,app.data.getString(root(d)+"token"))&&ours==app.data.getBoolean(a)&&theirs==app.data.getBoolean(b),"Обновите меню");
                app.data.set(a,ours?null:true);if(ours&&theirs)app.data.set(b,null);
                app.audit(p,"alliance "+c+" "+d+" "+!ours);diplomacy(p,c,page);
            });
        }
        if(list.isEmpty())m.button(13,Material.PAPER,"Других кланов пока нет","",()->menu(p));
        if(page>0)m.button(27,Material.ARROW,"←","",()->diplomacy(p,c,page-1));
        if(list.size()>27*page+27)m.button(35,Material.ARROW,"→","",()->diplomacy(p,c,page+1));
        m.button(31,Material.WHITE_BANNER,"Назад","",()->menu(p));app.show(p,m);
    }
    void treasury(Player p,String c){
        check(app.enabled("economy"),"Экономика отключена");
        require(p,c,0);String k=root(c);Panel m=new Panel("Казна • "+app.data.getLong(k+"bank"));
        for(boolean take:new boolean[]{false,true}){
            m.button(take?15:11,take?Material.GOLD_INGOT:Material.EMERALD,take?"Снять":"Внести",take?"Только лидер • введите сумму":"Монеты с личного баланса",()->app.ask(p,"Введите целую сумму",v->{
                require(p,c,take?3:0);check(app.enabled("economy"),"Экономика отключена");long n=app.amount(v);
                long next=Math.addExact(app.data.getLong(k+"bank"),take?-n:n);check(next>=0&&next<=9007199254740991L,"Недостаточно средств или превышен лимит");
                app.adjust(p,"coins",take?n:-n,"Казна "+c);
                app.data.set(k+"bank",next);app.append(k+"ledger",java.time.Instant.now()+" | "+p.getName()+" "+(take?"−":"+")+n);treasury(p,c);
            }));
        }
        int l=level(c);long xp=app.data.getLong(k+"xp"),need=Math.max(1,app.cfg("community").getLong("clan.xp",100))*l,price=Math.max(0,app.cfg("community").getLong("clan.upgrade",1000))*l;
        m.button(13,Material.EXPERIENCE_BOTTLE,"Уровень "+l,xp+" / "+need+" XP • за активность | Улучшить за "+price+" из казны | Вместимость сейчас "+capacity(c),()->{
            require(p,c,2);check(level(c)==l&&l<app.cfg("community").getInt("clan.max-level",10),"Уровень недоступен");
            long bank=app.data.getLong(k+"bank");check(price>=0&&need>0&&bank>=price&&app.data.getLong(k+"xp")>=need,"Не хватает опыта или монет");
            app.data.set(k+"bank",bank-price);app.data.set(k+"xp",app.data.getLong(k+"xp")-need);app.data.set(k+"level",l+1);
            app.append(k+"ledger",java.time.Instant.now()+" | "+p.getName()+" • уровень "+(l+1)+" −"+price);treasury(p,c);
        });
        m.button(22,Material.BOOK,"Журнал","Пополнения, снятия и развитие",()->app.lines(p,"Казна",k+"ledger",0));
        m.button(31,Material.ARROW,"Назад","",()->menu(p));app.show(p,m);
    }
    void menu(Player p){
        UUID id=p.getUniqueId();String c=group(id);Panel m=new Panel(app.tr(p,"Кланы","Clans")+" • "+name(c));
        m.design("clans",27,28,30,31);m.button(28,Material.GOLD_INGOT,"Рейтинг","Четыре категории",()->rating(p,0,0));
        if(c.isEmpty()){
            m.button(12,Material.WHITE_BANNER,app.tr(p,"Создать клан","Create clan"),"/clan create Aurora | 3–16 • A–Z, А–Я, 0–9, _",()->app.ask(p,app.tr(p,"Название клана","Clan name"),v->app.run(p,"clan","create",v)));
            String invite=app.data.getString("inviteClan."+id+".name","");
            if(!invite.isEmpty()&&app.data.getLong("inviteClan."+id+".until")>app.now())m.button(14,Material.EMERALD,app.tr(p,"Вступить","Join"),name(invite),()->app.run(p,"clan","accept",invite));
        }else{
            m.button(30,Material.EXPERIENCE_BOTTLE,"Развитие","Бонусы, места и радиус",()->upgrades(p,c));
            if(role(c,id)==3)m.button(31,Material.PAINTING,"Герб","Цвет и символ в TAB и чате",()->emblem(p,c));
            m.button(4,Material.WHITE_BANNER,badge(c).isBlank()?name(c):badge(c),"♛ "+player(owner(c))+" | "+members(c).size()+" | /clan chat ...",()->app.run(p,"clan","info"));
            m.button(10,Material.GOLD_BLOCK,"Казна • "+app.data.getLong(root(c)+"bank"),"История, пополнение и развитие",()->treasury(p,c));
            m.button(11,Material.RED_BED,"На базу","/clan home",()->app.run(p,"clan","home"));
            m.button(13,Material.BOOK,"Роли • "+rank(role(c,id)),"Выберите участника",()->roster(p,c,0));
            m.button(15,Material.MAP,"Союзы","Предложения и партнёры",()->diplomacy(p,c,0));
            m.button(16,Material.BEACON,"Клановая территория","Купить блок • "+app.claims.clanPrice()+" монет | Оплата с личного баланса лидера",()->app.run(p,"region","buy","clan"));
            if(role(c,id)>=2)m.button(20,Material.COMPASS,"Назначить базу","Сохранить текущую позицию",()->app.run(p,"clan","sethome"));
            m.button(24,Material.FEATHER,"Клановый чат","Введите сообщение",()->app.ask(p,"Текст",v->app.run(p,"clan","chat",v)));
            if(role(c,id)==1||role(c,id)==2)m.button(12,Material.PLAYER_HEAD,"Пригласить","Введите ник",()->app.ask(p,"Ник",v->app.run(p,"clan","invite",v)));
            if(owner(c).equals(id.toString())){
                m.button(12,Material.PLAYER_HEAD,app.tr(p,"Пригласить","Invite"),"/clan invite Steve",()->app.ask(p,app.tr(p,"Ник игрока","Player name"),v->app.run(p,"clan","invite",v)));
                m.button(14,Material.RED_DYE,app.tr(p,"Исключить","Kick"),"/clan kick Steve",()->app.ask(p,app.tr(p,"Ник игрока","Player name"),v->app.run(p,"clan","kick",v)));
                m.button(22,Material.TNT,app.tr(p,"Распустить","Disband"),"/clan disband "+name(c),()->app.ask(p,app.tr(p,"Для удаления повторите название","Repeat the name to delete"),v->app.run(p,"clan","disband",v)));
            }else m.button(22,Material.OAK_DOOR,app.tr(p,"Выйти","Leave"),"/clan leave",()->app.run(p,"clan","leave"));
        }
        m.button(27,Material.ARROW,"/menu","",()->app.run(p,"menu"));
        m.button(35,Material.BARRIER,app.word(p,"button-close"),"",p::closeInventory);app.show(p,m);
    }
    void run(Player p,String[] a){
        if(a.length==0){menu(p);return;}
        UUID uid=p.getUniqueId();String id=uid.toString(),c=group(uid),k="clans."+c+".",op=a[0].toLowerCase(Locale.ROOT);
        String inv="inviteClan."+id+".";
        if(op.equals("top")){rating(p,0,0);return;}
        if(op.equals("create")||op.equals("accept")){
            check(c.isEmpty(),app.tr(p,"Вы уже в клане","Already in a clan"));
            String title=op.equals("accept")?app.data.getString(inv+"name",""):app.arg(a,1);
            check(title.matches("[a-zA-Zа-яА-ЯёЁ0-9_]{3,16}")&&(op.equals("accept")||a.length==2),"/clan create Aurora • 3–16");
            c=title.toLowerCase(Locale.ROOT);k="clans."+c+".";
            if(op.equals("create")){
                check(!app.data.contains("clans."+c),app.tr(p,"Название занято","Name taken"));
                app.data.set(k+"owner",id);app.data.set(k+"name",title);app.data.set(k+"token",UUID.randomUUID().toString());
            }else{
                check((a.length==1||a[1].equalsIgnoreCase(c))&&app.data.getLong(inv+"until")>app.now()&&app.data.getString(inv+"token","").equals(app.data.getString(k+"token")),app.tr(p,"Нет действующего приглашения","Invitation expired"));
                check(members(c).size()<capacity(c),app.tr(p,"Клан заполнен","Clan full"));
            }
            app.append(k+"members",id);app.data.set("membership."+id,c);app.data.set("inviteClan."+id,null);
        }else{
            check(!c.isEmpty(),"/clan create Aurora");
            boolean leader=id.equals(owner(c));var list=members(c);
            if(Set.of("kick","disband").contains(op))check(leader,app.tr(p,"Только лидер","Leader only"));
            switch(op){
                case "info" -> {app.say(p,"§b"+name(c)+" §7• ♛ "+player(owner(c)));for(String member:list)p.sendMessage(" §8• §f"+player(member));return;}
                case "home" -> {Location dest=app.data.getLocation(k+"base");check(dest!=null&&dest.isWorldLoaded(),"База не установлена");p.closeInventory();String token=app.data.getString(k+"token");app.travel(p,dest,()->p.hasPermission("mayak.feature.clan")&&Objects.equals(token,app.data.getString(root(group(uid))+"token")));return;}
                case "sethome" -> {require(p,c,2);app.data.set(k+"base",p.getLocation());app.say(p,"База сохранена");}
                case "bank" -> {treasury(p,c);return;}
                case "roles" -> {roster(p,c,0);return;}
                case "allies" -> {diplomacy(p,c,0);return;}
                case "invite" -> {
                    require(p,c,1);
                    Player q=app.online(app.arg(a,1));check(p.canSee(q)&&group(q.getUniqueId()).isEmpty(),app.tr(p,"Игрок недоступен","Player unavailable"));
                    String key="inviteClan."+q.getUniqueId()+".";
                    app.data.set(key+"name",c);app.data.set(key+"token",app.data.getString(k+"token"));app.data.set(key+"until",app.now()+120000);
                    app.hub.notice(q.getUniqueId(),"Приглашение в "+name(c)+" • /clan");app.say(q,"§b"+name(c)+" §7• /clan accept "+c+" • 120 s");app.say(p,"✓ "+q.getName());
                }
                case "kick","leave" -> {
                    String target=op.equals("leave")?id:list.stream().filter(u->player(u).equalsIgnoreCase(app.arg(a,1))).findFirst().orElse("");
                    check(!owner(c).equals(target),"/clan disband "+name(c));check(list.remove(target),"/clan info");
                    app.data.set(k+"members",list);app.data.set("membership."+target,null);app.data.set(k+"roles."+target,null);
                }
                case "disband" -> {
                    check(app.arg(a,1).equalsIgnoreCase(c),"/clan disband "+name(c));
                    check(app.data.getLong(k+"bank")==0&&!app.claims.hasClan(c),"Сначала снимите деньги и удалите клановые регионы");
                    for(String other:app.data.getConfigurationSection("clans").getKeys(false))app.data.set(root(other)+"allies."+c,null);
                    for(String member:list)app.data.set("membership."+member,null);
                    app.data.set("clans."+c,null);
                }
                case "chat" -> {
                    check(!app.blocked(p),"Mute");String text=ChatColor.stripColor(app.rest(a,1));
                    for(Player q:Bukkit.getOnlinePlayers())if(list.contains(q.getUniqueId().toString())&&!app.flag(q,"ignore."+id))q.sendMessage("§3["+name(c)+"] §f"+p.getName()+" §8› §b"+text);
                    return;
                }
                default -> throw new IllegalArgumentException("/clan create | invite | accept | info | chat | kick | leave | disband");
            }
        }
        app.save();menu(p);
    }
}
