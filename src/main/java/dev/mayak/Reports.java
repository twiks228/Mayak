package dev.mayak;
import org.bukkit.*;
import org.bukkit.entity.Player;
import java.util.*;
import dev.mayak.Mayak.Panel;

final class Reports {
    final Mayak app;
    Reports(Mayak app){this.app=app;}
    enum State { OPEN, TAKEN, CLOSED }
    String key(int id){return "cases."+id+".";}
    State state(int id){return State.valueOf(app.data.getString(key(id)+"state","OPEN"));}
    String get(int id,String field){return app.data.getString(key(id)+field,"—");}
    String label(Player p,State s){return switch(s){
        case OPEN -> app.tr(p,"§eНовая","§eOpen");
        case TAKEN -> app.tr(p,"§bВ работе","§bAssigned");
        case CLOSED -> app.tr(p,"§aЗакрыта","§aClosed");
    };}
    void categories(Player p,UUID target){
        Panel m=new Panel("Категория жалобы");int i=10;
        for(String type:app.cfg("community").getStringList("report-categories")){
            if(i>25)break;
            m.button(i++,Material.PAPER,type,"Опишите ситуацию в чате | Увидит только персонал",()->app.ask(p,"Что произошло?",v->{
                var q=Bukkit.getPlayer(target);if(q!=null&&p.hasPermission("mayak.use"))file(p,new String[]{q.getName(),v},type);else app.say(p,"Игрок вышел");
            }));
        }
        m.button(31,Material.BARRIER,"Отмена","",p::closeInventory);app.show(p,m);
    }
    void file(Player p,String[] a){file(p,a,"Другое");}
    void file(Player p,String[] a,String category){
        Player target=app.online(app.arg(a,0));
        if(!p.canSee(target)||target==p)throw new IllegalArgumentException("/report <ник> <причина>");
        if(a.length<2){categories(p,target.getUniqueId());return;}
        String reason=clean(app.rest(a,1));
        String last=app.key(p)+"lastReport";
        long wait=app.data.getLong(last)+1000L*app.getConfig().getInt("report-delay",30)-app.now();
        if(wait>0)throw new IllegalArgumentException("⏳ "+(wait/1000+1)+" s");
        int id=app.data.getStringList("reports").size()+1;
        app.data.set(last,app.now());app.data.set(key(id)+"category",category);
        app.data.set(key(id)+"author",p.getUniqueId().toString());
        app.data.set(key(id)+"target",target.getUniqueId().toString());
        app.data.set(key(id)+"date",java.time.Instant.now().toString().substring(0,16).replace('T',' ')+" UTC");
        app.hub.discord("report","#"+id+" • "+category+" • "+target.getName());app.append("reports",p.getName()+" → "+target.getName()+" • "+reason);
        app.say(p,app.tr(p,"Жалоба отправлена • №","Report sent • #")+id);
        for(Player q:Bukkit.getOnlinePlayers())if(app.admin(q))app.hub.notice(q.getUniqueId(),"/reports "+id+" • "+p.getName()+" → "+target.getName());
    }
    String clean(String s){
        String v=ChatColor.stripColor(s).replace('|',' ').trim();
        if(v.length()<3||v.length()>180)throw new IllegalArgumentException("3–180 символов / characters");return v;
    }
    String summary(Player p){
        int open=0,taken=0;
        for(int i=app.data.getStringList("reports").size();i>0;i--){
            if(state(i)==State.OPEN)open++;
            if(state(i)==State.TAKEN)taken++;
        }
        return app.tr(p,"§eНовые • ","§eOpen • ")+open+app.tr(p," | §bВ работе • "," | §bAssigned • ")+taken;
    }
    String wrap(String text){
        StringBuilder lines=new StringBuilder();int len=0;
        for(String word:text.replace('|',' ').split(" +")){
            if(len+word.length()>35){lines.append(" | ");len=0;}
            lines.append(word).append(' ');len+=word.length()+1;
        }
        return lines.toString();
    }
    void open(Player p,String[] a){
        if(!app.admin(p))return;
        if(a.length==0){list(p,0,0);return;}
        if(!a[0].matches("[1-9][0-9]{0,7}"))throw new IllegalArgumentException("/reports [№]");
        detail(p,Integer.parseInt(a[0]),0,0);
    }
    void list(Player p,int filter,int page){
        if(!app.admin(p))return;
        var rows=app.data.getStringList("reports");var ids=new ArrayList<Integer>();
        for(int i=rows.size();i>0;i--)if(switch(filter){
            case 0 -> state(i)!=State.CLOSED;
            case 1 -> state(i)==State.TAKEN&&get(i,"staffId").equals(p.getUniqueId().toString());
            default -> state(i)==State.CLOSED;
        })ids.add(i);
        ids.sort(Comparator.comparingInt((Integer i)->app.data.getInt(key(i)+"priority")).reversed());
        int n=Math.min(page,Math.max(0,(ids.size()-1)/27));
        Panel m=new Panel(app.tr(p,"Жалобы","Reports")+" • "+ids.size()+" / "+rows.size());
        for(int i=n*27;i<Math.min(n*27+27,ids.size());i++){
            int id=ids.get(i);State st=state(id);
            m.button(i%27,st==State.OPEN?Material.PAPER:st==State.TAKEN?Material.WRITABLE_BOOK:Material.BOOK,"#"+id+" "+get(id,"category")+" "+label(p,st)+(app.data.getInt(key(id)+"priority")>0?" §c★":""),
                wrap(rows.get(id-1))+" | "+get(id,"date")+" | ⚑ "+get(id,"staff"),()->detail(p,id,filter,n));
        }
        if(ids.isEmpty())m.button(13,Material.GLASS_BOTTLE,app.tr(p,"Здесь пока пусто","Nothing here yet"),"",()->list(p,filter,0));
        if(n>0)m.button(27,Material.ARROW,"←","",()->list(p,filter,n-1));
        m.button(28,Material.HOPPER,app.tr(p,"Активные","Active"),"",()->list(p,0,0));
        m.button(29,Material.NAME_TAG,app.tr(p,"Мои","Mine"),"",()->list(p,1,0));
        m.button(30,Material.BOOKSHELF,app.tr(p,"Архив","Archive"),"",()->list(p,2,0));
        m.button(32,Material.CLOCK,app.tr(p,"Обновить","Refresh"),"",()->list(p,filter,n));
        m.button(33,Material.COMPARATOR,"/admin","",()->app.adminPanel(p));
        m.button(34,Material.BARRIER,app.word(p,"button-close"),"",p::closeInventory);
        if(n*27+27<ids.size())m.button(35,Material.ARROW,"→","",()->list(p,filter,n+1));
        app.show(p,m);
    }
    void detail(Player p,int id,int f,int page){
        if(!app.admin(p))return;
        var rows=app.data.getStringList("reports");
        if(id<1||id>rows.size()){app.say(p,app.tr(p,"Жалоба не найдена","Report not found"));return;}
        Panel m=new Panel("#"+id+" • "+label(p,state(id)));
        int rev=app.data.getInt(key(id)+"rev");
        m.button(4,Material.PAPER,"#"+id,wrap(rows.get(id-1))+" | "+get(id,"date")+" | ⚑ "+get(id,"staff")+" | "+wrap(get(id,"result")),()->app.say(p,rows.get(id-1)));
        switch(state(id)){
            case OPEN -> m.button(12,Material.LIME_DYE,app.tr(p,"Принять","Take"),p.getName(),()->change(p,id,rev,State.TAKEN,""));
            case TAKEN -> {
                if(get(id,"staffId").equals(p.getUniqueId().toString())||p.isOp()){
                    m.button(12,Material.EMERALD,app.tr(p,"Закрыть с ответом","Resolve"),app.tr(p,"Ответ увидит автор • cancel для отмены","Author sees your reply • cancel to abort"),()->app.ask(p,app.tr(p,"Введите итог проверки","Enter outcome"),v->change(p,id,rev,State.CLOSED,clean(v))));
                    m.button(14,Material.YELLOW_DYE,app.tr(p,"Вернуть в очередь","Release"),"",()->change(p,id,rev,State.OPEN,""));
                }
            }
            case CLOSED -> m.button(12,Material.CLOCK,app.tr(p,"Открыть повторно","Reopen"),get(id,"result"),()->change(p,id,rev,State.OPEN,""));
        }
        if(app.data.contains(key(id)+"target"))m.button(22,Material.SPYGLASS,app.tr(p,"История наказаний","History"),"/history",()->{
            if(!app.admin(p))return;
            Player q=Bukkit.getPlayer(UUID.fromString(get(id,"target")));
            if(q!=null)app.run(p,"history",q.getName());else app.say(p,"Offline");
        });
        String base=key(id);
        m.button(10,Material.BLAZE_POWDER,"Приоритет • "+app.data.getInt(base+"priority"),"0 обычный • 1 высокий • 2 срочный | Нажмите для смены",()->{
            if(!app.admin(p))return;app.data.set(base+"priority",(app.data.getInt(base+"priority")+1)%3);app.audit(p,"priority #"+id);detail(p,id,f,page);
        });
        m.button(16,Material.FEATHER,"Заметка персонала","Скрыта от автора жалобы",()->app.ask(p,"Введите комментарий",v->{if(app.admin(p)){app.append(base+"notes",p.getName()+" • "+clean(v));detail(p,id,f,page);}}));
        m.button(20,Material.WRITABLE_BOOK,"Комментарии","Только персонал",()->{if(app.admin(p))app.lines(p,"Заметки",base+"notes",0);});
        if(app.data.contains(base+"target"))m.button(24,Material.IRON_AXE,"Модерация","Наблюдать и выбрать наказание",()->app.community.tools(p,UUID.fromString(get(id,"target"))));
        m.button(27,Material.ARROW,"←","",()->list(p,f,page));
        m.button(31,Material.CLOCK,app.tr(p,"Обновить","Refresh"),"",()->detail(p,id,f,page));
        m.button(35,Material.BARRIER,app.word(p,"button-close"),"",p::closeInventory);app.show(p,m);
    }
    void change(Player p,int id,int rev,State next,String result){
        if(!app.admin(p)||!p.isOnline())return;
        String k=key(id);
        if(app.data.getInt(k+"rev")!=rev){app.say(p,app.tr(p,"Статус изменился","Status changed"));detail(p,id,0,0);return;}
        if(state(id)==State.TAKEN&&!get(id,"staffId").equals(p.getUniqueId().toString())&&!p.isOp())return;
        if(next==State.CLOSED)app.community.inc("staffStats."+p.getUniqueId()+".closed");
        app.data.set(k+"rev",rev+1);app.data.set(k+"state",next.name());
        app.data.set(k+"staff",next==State.OPEN?null:p.getName());app.data.set(k+"staffId",next==State.OPEN?null:p.getUniqueId().toString());
        app.data.set(k+"result",result.isEmpty()?null:result);app.audit(p,"report #"+id+" "+next+" "+result);
        if(app.data.contains(k+"author")){
            UUID uid=UUID.fromString(get(id,"author"));Player author=Bukkit.getPlayer(uid);
            app.hub.notice(uid,"Жалоба #"+id+" • "+next+" "+result);
            if(author!=null)app.say(author,"#"+id+" • "+label(author,next)+" "+result);
            else app.append("reportUpdates."+uid,"#"+id+" • "+next+" "+result);
        }
        detail(p,id,0,0);
    }
    void notifyAuthor(Player p){
        String k="reportUpdates."+p.getUniqueId();var list=app.data.getStringList(k);
        if(!list.isEmpty()){list.forEach(v->app.say(p,v));app.data.set(k,null);app.save();}
    }
}
