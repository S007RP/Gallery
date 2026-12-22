package org.fossify.gallery.activities

import android.app.AlertDialog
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
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import org.fossify.gallery.R
import org.fossify.gallery.databases.FaceDatabase
import org.fossify.gallery.databases.SavedFace

class PersonPhotosActivity : SimpleActivity() {

    private val bitmapCache = HashMap<String, Bitmap?>()
    private var displayedPhotos: List<SavedFace> = emptyList()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_person_photos)

        val personId = intent.getIntExtra("person_id", -1)
        val personName = intent.getStringExtra("person_name") ?: "মানুষ #$personId"
        title = "মুখ গ্যালারি"

        val nameText = findViewById<TextView>(R.id.personNameText)
        val gridView = findViewById<GridView>(R.id.photosGridView)

        nameText.text = "$personName — ছবি লোড হচ্ছে..."

        // গ্রিডের কোনো ছবিতে চাপ দিলে বড় করে দেখা যাবে
        gridView.setOnItemClickListener { _, _, position, _ ->
            val photo = displayedPhotos.getOrNull(position) ?: return@setOnItemClickListener
            showFullPhoto(photo.imagePath)
        }

        Thread {
            val dao = FaceDatabase.getInstance(this).savedFaceDao()
            val allFaces = runBlocking { dao.getAllFaces() }
            val filtered = allFaces.filter { face ->
                val pid = if (face.personId > 0) face.personId else face.id.toInt()
                pid == personId
            }

            mainHandler.post {
                if (filtered.isEmpty()) {
                    nameText.text = "$personName — কোনো ছবি পাওয়া যায়নি"
                } else {
                    displayedPhotos = filtered
                    nameText.text = "$personName — ${filtered.size} টি ছবি"
                    gridView.adapter = PhotoGridAdapter(filtered)
                }
            }
        }.start()
    }

    private fun showFullPhoto(path: String) {
        // বড় ছবি পেছনের থ্রেডে ছোট (inSampleSize = 2) করে লোড হবে যেন পর্দা আটকে না যায়
        Thread {
            val options = BitmapFactory.Options().apply {
                inSampleSize = 2
            }
            val bitmap = BitmapFactory.decodeFile(path, options)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (bitmap == null) {
                    Toast.makeText(this, "ছবি খোলা যায়নি", Toast.LENGTH_SHORT).show()
                    return@post
                }

                val imageView = ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(16, 16, 16, 16)
                }

                AlertDialog.Builder(this)
                    .setView(imageView)
                    .setPositiveButton("বন্ধ করুন", null)
                    .show()
            }
        }.start()
    }

    private inner class PhotoGridAdapter(private val photos: List<SavedFace>) : BaseAdapter() {
        override fun getCount(): Int = photos.size
        override fun getItem(position: Int): Any = photos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val imageView = (convertView as? ImageView) ?: ImageView(this@PersonPhotosActivity).apply {
                layoutParams = ViewGroup.LayoutParams(300, 300)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(6, 6, 6, 6)
            }

            val path = photos[position].imagePath
            imageView.tag = path

            val cached = bitmapCache[path]
            if (cached != null) {
                imageView.setImageBitmap(cached)
            } else {
                imageView.setImageResource(android.R.drawable.ic_menu_gallery)
                // ছবি ছোট করে পেছনের থ্রেডে লোড হবে
                Thread {
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 8
                    }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        bitmapCache[path] = bitmap
                        // স্ক্রল হয়ে অন্য ছবি হয়ে গেলে ভুল ছবি বসানো এড়াতে ট্যাগ মিলিয়ে দেখা
                        if (imageView.tag == path && bitmap != null) {
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }.start()
            }
            return imageView
        }
    }
}
