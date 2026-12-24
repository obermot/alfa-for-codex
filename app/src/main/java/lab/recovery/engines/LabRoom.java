package lab.recovery.engines;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.Index;
import androidx.room.RoomDatabase;

@Database(entities={LabRoom.Entry.class},version=5,exportSchema=false)
public abstract class LabRoom extends RoomDatabase {
    @Entity(tableName="lab_entries",indices={@Index("state")})
    public static class Entry {
        @PrimaryKey(autoGenerate=true) public long id;
        @NonNull public String body="";
        @NonNull public String state="";
    }
}
