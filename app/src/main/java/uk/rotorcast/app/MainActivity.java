package uk.rotorcast.app;

import android.Manifest;
import android.app.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.net.SocketTimeoutException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static uk.rotorcast.app.ForecastService.*;
import static uk.rotorcast.app.Weather.*;

public class MainActivity extends Screen {
    private static class State {
        int model,offset;
        boolean daylight=true,editing=true;
        LocalDate today=LocalDate.now(UK);
        Place place;
        Weather weather;
        long checked;
        State(int model){this.model=model;offset=1;}
    }
    private State s;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newFixedThreadPool(2), second=Executors.newSingleThreadExecutor();
    private Future<?> task;
    private int generation;
    private boolean busy,active;
    private EditText query;
    private LinearLayout slots;
    private LocationManager manager;
    private LocationListener locating;
    private AlertDialog popup;
    private final Runnable timeout=()->error("That took too long. Try a town or postcode, or check your connection.");
    private final Runnable minute=new Runnable(){
        public void run(){
            LocalDate now=LocalDate.now(UK);
            if(!busy && !s.editing && s.place!=null && s.weather!=null && (!now.equals(s.today) || stale())){
                s.today=now;fetch(s.place);
            }else if(!busy && !s.editing && s.weather!=null && s.offset==0){
                refreshRows();
            }
            if(active)ui.postDelayed(this,60000);
        }
    };
    private long now(){return Instant.now().getEpochSecond();}
    private boolean stale(){long age=now()-s.checked;return age<0||age>=1800;}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        s=(State)getLastNonConfigurationInstance();
        if(s==null){
            int last=getPreferences(0).getInt("model",0);
            s=new State(last>=0&&last<NAMES.length?last:0);
        }
        setScreen();
        if(s.editing||s.place==null)home();
        else if(s.weather!=null && !stale())forecastView();
        else fetch(s.place);
    }
    @Override public Object onRetainNonConfigurationInstance(){return s;}
    @Override protected void onResume(){
        super.onResume();active=true;ui.removeCallbacks(minute);minute.run();
    }
    @Override protected void onPause(){
        active=false;ui.removeCallbacks(minute);
        if(locating!=null)error("Location paused. Tap Use my location to try again.");
        super.onPause();
    }
    @Override protected void onDestroy(){
        cancel();ui.removeCallbacksAndMessages(null);worker.shutdownNow();second.shutdownNow();
        if(popup!=null)popup.dismiss();
        super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(busy){cancel();returnToPrevious();}
        else if(s.editing && s.place!=null)returnToPrevious();
        else super.onBackPressed();
    }
    private void returnToPrevious(){
        if(s.place==null)home();
        else if(s.weather==null||stale()||!s.today.equals(LocalDate.now(UK)))fetch(s.place);
        else forecastView();
    }
    private String dayName(int n){
        String suffix=LocalDate.now(UK).plusDays(n).format(DateTimeFormatter.ofPattern("EEE d MMM",Locale.UK));
        return (n==0?"Today · ":n==1?"Tomorrow · ":"")+suffix;
    }
    private void choose(String title,String[] list,int selected,Consumer<Integer> chosen){
        if(isFinishing()||isDestroyed()||!active)return;
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(title).setNegativeButton("Cancel",null);
        android.content.DialogInterface.OnClickListener listener=(d,i)->{d.dismiss();chosen.accept(i);};
        if(selected<0)b.setItems(list,listener);else b.setSingleChoiceItems(list,selected,listener);
        popup=b.show();
    }
    private void filters(){
        selector(body,dayName(s.offset),R.drawable.calendar,()->{
            String[] days=new String[7];
            for(int i=0;i<7;i++)days[i]=dayName(i);
            choose("Forecast day",days,s.offset,n->{s.offset=n;redraw();});
        });
        selector(body,NAMES[s.model],R.drawable.drone,()->choose("Your drone",NAMES,s.model,n->{
            s.model=n;getPreferences(0).edit().putInt("model",n).apply();redraw();
        }));
    }
    private void redraw(){
        if(s.editing){
            String text=query.getText().toString();home();query.setText(text);query.setSelection(text.length());
        }else returnToPrevious();
    }
    private void home(){
        cancel();s.editing=true;layout(true,this::checks);
        label(body,"Where will you fly?",29,INK,true);
        top(label(body,"Check wind, gusts and rain hour by hour.",16,MUTED,false),6);
        filters();
        top(label(body,"Flight location",15,INK,true),19);
        LinearLayout field=box(body,true);top(field,7);
        field.setBackground(surface(WHITE,16,LINE));pad(field,5,5);
        query=new EditText(this);query.setHint("UK town or postcode");query.setHintTextColor(MUTED);
        query.setTextColor(INK);query.setBackground(null);query.setSingleLine();query.setTextSize(16);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setOnEditorActionListener((v,id,e)->{search();return true;});
        pad(query,9,0);field.addView(query,new LinearLayout.LayoutParams(0,dp(48),1));
        action(field,"Search",BLUE,PALE,15,this::search);
        TextView gps=action(body,"Use my location",WHITE,BLUE,17,this::gps);
        top(gps,13);gps.setMinHeight(dp(56));icon(gps,R.drawable.gps,WHITE,false);
        top(label(body,"GPS is optional. Only rounded coordinates go to Open-Meteo. Postcodes go to postcodes.io.",14,MUTED,false),13);
        if(s.place!=null)top(action(body,"Back to "+s.place.name,BLUE,PALE,15,this::returnToPrevious),12);
    }
    private void search(){
        String term=query.getText().toString().trim();
        if(term.length()<2){query.setError("Enter a UK town or postcode");return;}
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(),0);
        run("Finding your location…",()->find(term),places->{
            if(places.size()==1){fetch(places.get(0));return;}
            home();query.setText(term);
            String[] names=new String[places.size()];
            for(int i=0;i<places.size();i++)names[i]=places.get(i).label();
            choose("Choose a location",names,-1,i->fetch(places.get(i)));
        });
    }
    private void cancel(){
        generation++;busy=false;ui.removeCallbacks(timeout);
        if(task!=null){task.cancel(true);task=null;}
        if(locating!=null){
            try{manager.removeUpdates(locating);}catch(RuntimeException ignored){}
            locating=null;
        }
    }
    private void pending(String text){
        cancel();busy=true;layout(false,this::checks);
        ProgressBar progress=new ProgressBar(this);LinearLayout.LayoutParams lp=size(dp(36),dp(36));lp.gravity=Gravity.CENTER;
        body.addView(progress,lp);
        TextView msg=label(body,text,19,INK,true);msg.setGravity(Gravity.CENTER);top(msg,15);
        top(action(body,"Cancel",BLUE,PALE,16,()->{cancel();home();}),20);
        ui.postDelayed(()->{if(busy && msg.isAttachedToWindow())msg.setText("Still waiting… You can cancel and retry.");},10500);
        ui.postDelayed(timeout,34000);
    }
    private void error(String msg){
        cancel();layout(false,this::checks);
        label(body,"Unable to load",24,INK,true);top(label(body,msg,16,MUTED,false),10);
        if(!s.editing&&s.place!=null)top(action(body,"Retry · "+s.place.name,WHITE,BLUE,16,()->fetch(s.place)),18);
        top(action(body,"Choose location",BLUE,PALE,16,this::home),12);
    }
    private <T> void run(String text,Callable<T> call,Consumer<T> next){
        pending(text);int token=generation;
        task=worker.submit(()->{
            try{
                T value=call.call();
                ui.post(()->{
                    if(token!=generation||isDestroyed())return;
                    task=null;busy=false;ui.removeCallbacks(timeout);
                    if(!active && value instanceof List){home();return;}
                    next.accept(value);
                });
            }catch(Exception e){
                String why=e instanceof Problem?e.getMessage():e instanceof SocketTimeoutException?
                    "The weather service timed out. Please try again.":"Check your internet connection and try again. The service may be unavailable.";
                ui.post(()->{if(token==generation&&!isDestroyed())error(why);});
            }
        });
    }
    private void fetch(Place p){
        s.editing=false;s.place=p;s.weather=null;s.today=LocalDate.now(UK);
        run("Checking the forecast…",()->forecast(p,second),weather->{
            s.weather=weather;s.checked=now();forecastView();
        });
    }
    private boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private void gps(){
        if(!granted(Manifest.permission.ACCESS_COARSE_LOCATION)){
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},42);
        }else locate();
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] values){
        super.onRequestPermissionsResult(request,names,values);
        if(request==42){
            if(granted(Manifest.permission.ACCESS_COARSE_LOCATION))locate();
            else {home();query.setError("Location permission is off. Search for a town or postcode.");}
        }
    }
    private void locate(){
        manager=getSystemService(LocationManager.class);
        if(manager==null){error("Location unavailable. Search for a town.");return;}
        pending("Getting a location fix…");ui.removeCallbacks(timeout);ui.postDelayed(timeout,16000);
        int token=generation;
        locating=new LocationListener(){
            public void onLocationChanged(Location l){
                if(generation!=token || l==null || !l.hasAccuracy() || l.getAccuracy()>6000)return;
                long age=SystemClock.elapsedRealtimeNanos()-l.getElapsedRealtimeNanos();
                if(age<0||age>120_000_000_000L)return;
                if(!Place.withinArea(l.getLatitude(),l.getLongitude())){
                    error("Choose a location in the UK.");return;
                }
                fetch(new Place("Current location","Approximate · UK time",l.getLatitude(),l.getLongitude()));
            }
            public void onProviderEnabled(String p){}
            public void onProviderDisabled(String p){}
            public void onStatusChanged(String p,int status,Bundle b){}
        };
        boolean listening=false;
        for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER,"fused"}){
            if(provider.equals(LocationManager.GPS_PROVIDER)&&!granted(Manifest.permission.ACCESS_FINE_LOCATION))continue;
            try {
                if(!manager.isProviderEnabled(provider))continue;
                manager.requestLocationUpdates(provider,1000,0,locating,Looper.getMainLooper());
                listening=true;
                Location previous=manager.getLastKnownLocation(provider);
                if(previous!=null){locating.onLocationChanged(previous);if(token!=generation)return;}
            }catch(IllegalArgumentException|SecurityException ignored){}
        }
        if(!listening)error("Location is off. Use a UK town or postcode instead.");
    }

    private void forecastView(){
        s.editing=false;layout(false,this::checks);
        LinearLayout place=box(body,true);
        TextView city=action(place,s.place.name,INK,0,25,this::home);
        pad(city,0,0);weight(city);city.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        icon(city,R.drawable.pin,BLUE,false);city.setContentDescription("Change location · "+s.place.name);
        TextView refresh=action(place,"",BLUE,PALE,14,()->fetch(s.place));icon(refresh,R.drawable.refresh,BLUE,false);
        refresh.setMinWidth(dp(48));refresh.setContentDescription("Refresh forecast");
        label(body,s.place.region+"  ·  Checked "+clock(s.checked),14,MUTED,false);
        filters();slots=box(body,false);refreshRows();
    }
    private void metric(LinearLayout parent,String title,int symbol,String value){
        LinearLayout group=box(parent,false);weight(group);
        TextView t=label(group,title,14,MUTED,false);t.setGravity(Gravity.CENTER);
        if(getResources().getConfiguration().screenWidthDp>=365){icon(t,symbol,BLUE,false);t.setCompoundDrawablePadding(dp(4));}
        TextView n=label(group,value,18,INK,true);n.setGravity(Gravity.CENTER);top(n,5);
    }
    private void refreshRows(){
        if(slots==null || s.weather==null || s.editing || busy)return;
        slots.removeAllViews();
        LocalDate date=s.today.plusDays(s.offset);
        Day d=s.weather.days.get(date);
        if(d==null || !d.complete(date)){
            top(label(slots,"Forecast incomplete. No flight outlook for this day.",17,AMBER,true),18);
            top(action(slots,"Retry",BLUE,PALE,16,()->fetch(s.place)),14);return;
        }
        long at=now();
        List<Hour> best=d.best(s.model,at);
        int checked=0,light=0,missing=0,code=0;
        double maxWind=0,maxGust=0,maxRain=0,low=100,high=-100;
        Map<String,Integer> reasons=new LinkedHashMap<>();
        for(Hour h:d.rows){
            maxWind=Math.max(maxWind,h.wind);maxGust=Math.max(maxGust,h.gust);
            maxRain=Math.max(maxRain,h.chance);low=Math.min(low,h.temp);high=Math.max(high,h.temp);
            code=Math.max(code,h.code);
            if(h.tested)checked++;
            if(!h.light||h.t<at)continue;
            light++;
            if(!h.known)missing++;
            String why=h.reason(s.model,at);
            if(!why.isEmpty())reasons.put(why,reasons.getOrDefault(why,0)+1);
        }
        boolean favourable=!best.isEmpty();
        boolean unknown=CAP[s.model]==0;
        String headline,sub;
        if(unknown){headline="Weather only";sub="Choose a listed model for a wind check.";}
        else if(light==0){headline="No full daylight hours left";sub="Check another day.";}
        else if(favourable){
            double gust=0,wind=0;
            for(Hour h:best){gust=Math.max(gust,h.gust);wind=Math.max(wind,h.wind);}
            headline="Best weather · "+clock(best.get(0).t)+"–"+clock(best.get(best.size()-1).t+3600);
            sub="Wind up to "+speed(wind)+" mph · Gusts to "+speed(gust)+" mph";
        }else if(missing>0){headline="Forecast incomplete";sub="No suitable hour confirmed. Check again later.";}
        else{
            headline="Hold off flying";
            List<String> keys=new ArrayList<>(reasons.keySet());
            keys.sort((a,b)->reasons.get(b)-reasons.get(a));
            sub=String.join(" · ",keys.subList(0,Math.min(2,keys.size())));
        }
        LinearLayout panel=box(slots,false);top(panel,14);pad(panel,16,14);
        int fg=favourable?GREEN:unknown?INK:AMBER;
        panel.setBackground(surface(favourable?MINT:unknown?PALE:PEACH,17,0));
        label(panel,headline,19,fg,true);top(label(panel,sub,15,fg,false),5);
        if(!unknown)top(label(panel,"Planning cap "+CAP[s.model]+" mph · Includes wind at 80 m",13,fg,true),6);
        top(label(slots,"Weather only. Recheck conditions and airspace before take-off.",14,MUTED,false),9);
        top(label(slots,sky(code)+"  ·  "+num(low,"°")+" to "+num(high,"°C"),19,INK,true),17);
        top(label(slots,"Daily peaks   ·   Sunrise "+clock(d.rise)+"   ·   Sunset "+clock(d.set),14,MUTED,false),4);
        LinearLayout stats=box(slots,true);top(stats,10);pad(stats,4,12);stats.setBackground(surface(PALE,16,0));
        metric(stats,"Wind",R.drawable.wind,speed(maxWind)+" mph");
        metric(stats,"Gusts",R.drawable.gust,speed(maxGust)+" mph");
        metric(stats,"Rain risk",R.drawable.drop,num(maxRain,"%"));
        top(label(slots,"Hourly forecast",21,INK,true),20);
        LinearLayout tabs=box(slots,true);top(tabs,10);
        for(int i=0;i<2;i++){
            boolean lightOnly=i==0,selected=lightOnly==s.daylight;
            TextView tab=action(tabs,lightOnly?"Daylight":"Full day",selected?WHITE:BLUE,selected?BLUE:PALE,15,
                    ()->{s.daylight=lightOnly;refreshRows();});
            tab.setSelected(selected);weight(tab);
            if(i==1)((LinearLayout.LayoutParams)tab.getLayoutParams()).leftMargin=dp(7);
        }
        top(label(slots,"UK time · Wind and gusts in mph. Tap for details.",14,MUTED,false),11);
        String cross=checked==0?"Open-Meteo Best Match only":checked==d.rows.size()?"Best Match + UK Met Office":"Best Match + partial UK Met Office";
        top(label(slots,cross,13,BLUE,true),4);
        table(new String[]{"Hour","Wind","Gust","80 m","Rain"},MUTED,null);
        for(Hour h:d.rows){
            if(s.daylight&&!h.light)continue;
            String why=h.reason(s.model,at);
            boolean past=h.t<at;
            int color=why.isEmpty()?GREEN:!h.light||past||unknown?MUTED:AMBER;
            String when=clock(h.t);
            if(d.rows.size()==25&&when.equals("01:00"))when+=clock(h.t+3600).equals("01:00")?" BST":" GMT";
            table(new String[]{when,speed(h.wind),speed(h.gust),speed(h.high),num(h.chance,"%")},color,
                    (why.isEmpty()?"Favourable weather":why)+"\n"+sky(h.code)+" · "+num(h.temp,"°C")+" · "+
                    (Double.isFinite(h.rain)?String.format(Locale.UK,"%.1f mm",h.rain):"– mm")+"\n"+
                    "Visibility "+(Double.isFinite(h.visibility)?String.format(Locale.UK,"%.1f km",h.visibility/1000):"–")+
                    (direction(h.direction).isEmpty()?"":" · Wind from "+direction(h.direction))+"\n"+
                    (h.tested?"Includes UK Met Office check":"Best Match only"));
        }
        top(label(slots,"Wind and gusts at 10 m, plus wind at 80 m. Rain risk includes snow. Daylight shows complete hours only.",14,MUTED,false),10);
        top(action(slots,"How the checks work",BLUE,PALE,15,this::checks),12);
        action(slots,"Weather by Open-Meteo",BLUE,0,14,()->link("https://open-meteo.com/"));
    }
    private void table(String[] text,int color,String detail){
        LinearLayout row=box(slots,true);row.setMinimumHeight(dp(detail==null?40:48));
        if(detail!=null)row.setBackground(surface(color==GREEN?MINT:color==AMBER?PEACH:0,10,0));
        pad(row,4,4);top(row,3);
        for(int i=0;i<text.length;i++){
            TextView cell=label(row,text[i],detail==null?14:15,color,true);
            cell.setGravity(Gravity.CENTER);cell.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,i==0?1.25f:1f));
        }
        if(detail==null)return;
        TextView note=label(slots,detail,15,INK,false);pad(note,12,11);note.setVisibility(View.GONE);
        row.setFocusable(true);row.setContentDescription(String.join(", ",text)+", "+detail.split("\n")[0]);
        row.setOnClickListener(v->note.setVisibility(note.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
    }
    private void checks(){
        ScrollView sc=new ScrollView(this);LinearLayout content=box(null,false);sc.addView(content);pad(content,21,12);
        int m=s.model;
        if(m<SPECS.length){
            label(content,NAMES[m]+" · "+CAP[m]+" mph planning cap",17,INK,true);
            top(label(content,"DJI rates wind resistance at "+RATING[m]+" m/s. The app uses about two thirds of this as a planning margin. The cap applies to wind at 10 m and 80 m and gusts at 10 m. Temperature range "+(m==0?"0":"−10")+" to 40°C.",15,MUTED,false),6);
            action(content,"DJI specifications",BLUE,0,15,()->link("https://www.dji.com/"+SPECS[m]+"/specs"));
        }
        label(content,"Weather checks",17,INK,true);
        top(label(content,"We show the longest upcoming run of full daylight hours with dry conditions, less than 20% precipitation risk, visibility of at least 5 km and no fog or nearby storm hours. No rating means no recommendation. A forecast cannot clear a flight.",15,MUTED,false),6);
        top(label(content,"Where available, we compare Open-Meteo Best Match with UK Met Office forecasts and take the higher wind, gust and precipitation values. Wind differences of 6 mph or more rule out an hour. Winds round up. Both feeds may use the same model.",15,MUTED,false),10);
        top(label(content,"Before take-off",17,INK,true),16);
        top(label(content,"Recheck wind, warnings, airspace, temporary restrictions and local permissions. Keep the drone in sight and below 120 m from the closest ground. Check the CAA rules and IDs for your model.",15,MUTED,false),6);
        top(action(content,"UK Drone Code",BLUE,PALE,15,()->link("https://www.caa.co.uk/drones/open-category/drone-code/")),10);
        top(action(content,"Airspace and NOTAMs",BLUE,PALE,15,()->link("https://nats-uk.ead-it.com/cms-nats/opencms/en/uas-restriction-zones/")),6);
        top(action(content,"Met Office warnings",BLUE,PALE,15,()->link("https://weather.metoffice.gov.uk/warnings-and-advice/uk-warnings")),6);
        top(label(content,"Location & data",17,INK,true),16);
        top(label(content,"Location is used on request. Only the drone selection is saved. Coordinates are rounded to two decimal places. Town names go to Open-Meteo (GeoNames), postcodes to postcodes.io. Forecasts via Open-Meteo under CC BY 4.0.",15,MUTED,false),6);
        action(content,"Data licence",BLUE,0,15,()->link("https://creativecommons.org/licenses/by/4.0/"));
        label(content,"Rotorcast UK 2.0 · No future app updates planned. Weather refreshes separately.",14,MUTED,false);
        popup=new AlertDialog.Builder(this).setTitle("UK flight checks").setView(sc).setPositiveButton("Close",null).show();
    }
}
