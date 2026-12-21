package dev.sprax.emakimono.download

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(entities = [JobRow::class, PageRow::class], version = 1, exportSchema = true)
abstract class DownloadDb : RoomDatabase() {
    abstract fun downloads(): DownloadDao
}
