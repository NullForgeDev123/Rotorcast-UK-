package uk.rotorcast.app;

import org.json.*;
import org.junit.Test;
import java.time.*;
import java.util.*;
import static org.junit.Assert.*;
import static uk.rotorcast.app.Weather.*;

public class WeatherTest {
    final LocalDate date=LocalDate.of(2026,12,29);
    JSONObject fixture(LocalDate d)throws Exception{
        long start=d.atStartOfDay(UK).toEpochSecond();
        JSONObject hourly=new JSONObject(),units=new JSONObject();
        for(String k:PRIMARY.split(",")){
            JSONArray a=new JSONArray();
            double val=k.equals(VIS)?9000:k.equals(CODE)?2:k.equals(RAIN)?0:8;
            for(int i=0;i<28;i++)a.put(val);
            hourly.put(k,a);units.put(k,"mp/h");
        }
        units.put(TEMP,"°C").put(VIS,"m").put(POP,"%").put(RAIN,"mm");
        JSONArray times=new JSONArray();
        for(int i=0;i<28;i++)times.put(start+i*3600);
        hourly.put("time",times);
        JSONObject daily=new JSONObject().put("sunrise",new JSONArray().put(start+8*3600+1))
                .put("sunset",new JSONArray().put(start+15*3600+120));
        return new JSONObject().put("hourly",hourly).put("hourly_units",units).put("daily",daily);
    }
    Day parse(JSONObject input)throws Exception{return new Weather(input,null).days.get(date);}
    @Test public void clockChanges()throws Exception{
        for(LocalDate d:Arrays.asList(date,LocalDate.of(2027,3,28),LocalDate.of(2027,10,31),LocalDate.of(2027,7,4))){
            Day day=new Weather(fixture(d),null).days.get(d);
            assertTrue(day.complete(d));assertEquals("00:00",clock(day.rows.get(0).t));
            assertEquals("00:00",clock(day.rows.get(day.rows.size()-1).t+3600));
        }
    }
    @Test public void droneAndGustBoundaries()throws Exception{
        JSONObject source=fixture(date);
        Day base=parse(source);assertEquals(6,base.best(0,0).size());
        source.getJSONObject("hourly").getJSONArray(GUST).put(12,15);
        Day day=parse(source);
        assertEquals(15,day.rows.get(11).gust,.01);
        assertEquals(3,day.best(0,0).size());
        assertEquals(6,day.best(1,0).size());
        assertEquals(6,day.best(2,0).size());
        assertEquals(0,day.best(6,0).size());
        assertEquals(0,day.best(0,day.set).size());
        assertEquals(2,day.best(2,day.rows.get(12).t+1).size());
        for(int i=0;i<SPECS.length;i++){
            Hour h=day.rows.get(13);h.gust=CAP[i];assertEquals("",h.reason(i,0));
            h.gust+=.1;assertEquals("Strong gusts",h.reason(i,0));
        }
    }
    @Test public void missingValuesAndHazards()throws Exception{
        String[] fields={TEMP,VIS,WIND,HIGH,GUST,RAIN,POP,CODE,CODE,CODE};
        double[] values={-1,4999,14,14,13,0.1,20,45,71,95};
        for(int i=0;i<fields.length;i++){
            JSONObject data=fixture(date);JSONArray a=data.getJSONObject("hourly").getJSONArray(fields[i]);
            a.put(12,values[i]);assertFalse(fields[i],parse(data).rows.get(11).reason(0,0).isEmpty());
            a.put(12,JSONObject.NULL);assertFalse(parse(data).rows.get(11).known);
        }
    }
    @Test public void extraModel()throws Exception{
        JSONObject second=fixture(date);second.getJSONObject("hourly").getJSONArray(GUST).put(12,17);
        Hour h=new Weather(fixture(date),second).days.get(date).rows.get(11);
        assertTrue(h.tested);assertEquals(17,h.gust,.001);
        assertEquals("Wind forecasts differ",h.reason(2,0));
        assertFalse(parse(fixture(date)).rows.get(11).tested);
    }
    @Test(expected=JSONException.class) public void unexpectedUnits()throws Exception{
        JSONObject source=fixture(date);source.getJSONObject("hourly_units").put(GUST,"km/h");parse(source);
    }
    @Test(expected=JSONException.class) public void rejectGaps()throws Exception{
        JSONObject source=fixture(date);source.getJSONObject("hourly").getJSONArray("time").put(10,0);parse(source);
    }
    @Test public void privacyAndSearch()throws Exception{
        ForecastService.Place p=new ForecastService.Place("Test","UK",51.123456,-1.748773);
        assertEquals(51.12,p.lat,.0001);assertEquals(-1.75,p.lon,.0001);
        assertFalse(ForecastService.Place.withinArea(40,20));
        try{ ForecastService.find("B1");fail("Incomplete postcode");}catch(ForecastService.Problem expected){}
    }
}
