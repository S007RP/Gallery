package org.fossify.gallery.activities

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import org.fossify.gallery.R
import org.fossify.gallery.databases.FaceDatabase
import org.fossify.gallery.databases.SavedFace

class PersonPhotosActivity : SimpleActivity() {

    private val bitmapCache = HashMap<String, Bitmap?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_person_photos)

        val personId = intent.getIntExtra("person_id", -1)
        val personName = intent.getStringExtra("person_name") ?: "মানুষ #$personId"
        title = "মুখ গ্যালারি"

        val nameText = findViewById<TextView>(R.id.personNameText)
        val gridView = findViewById<GridView>(R.id.photosGridView)

        nameText.text = "$personName — ছবি লোড হচ্ছে..."

        Thread {
            val dao = FaceDatabase.getInstance(this).savedFaceDao()
            val allFaces = runBlocking { dao.getAllFaces() }
            val filtered = allFaces.filter { face ->
                val pid = if (face.personId > 0) face.personId else face.id.toInt()
                pid == personId
            }

            Handler(Looper.getMainLooper()).post {
                if (filtered.isEmpty()) {
                    nameText.text = "$personName — কোনো ছবি পাওয়া যায়নি"
                } else {
                    nameText.text = "$personName — ${filtered.size} টি ছবি"
                    gridView.adapter = PhotoGridAdapter(filtered)
                }
            }
        }.start()
    }

    private inner class PhotoGridAdapter(private val photos: List<SavedFace>) : BaseAdapter() {
        override fun getCount(): Int = photos.size
        override fun getItem(position: Int): Any = photos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val imageView = (convertView as? ImageView) ?: ImageView(this@PersonPhotosActivity).apply {
                layoutParams = AbsListView.LayoutParams(300, 300)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(6, 6, 6, 6)
            }

            val path = photos[position].imagePath
            val cached = bitmapCache[path]
            if (cached != null) {
                imageView.setImageBitmap(cached)
            } else {
                // ছবি ছোট করে নেওয়া হচ্ছে যাতে ফোন হ্যাং না করে
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 8
                }
                val bitmap = BitmapFactory.decodeFile(path, options)
                bitmapCache[path] = bitmap
                if (bitmap != null) {
                    imageView.setImageBitmap(bitmap)
                } else {
                    imageView.setImageResource(android.R.drawable.ic_menu_gallery)
                }
            }
            return imageView
        }
    }
}
