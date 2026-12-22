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
    private var currentPersonId = -1
    private var currentPersonName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_person_photos)

        currentPersonId = intent.getIntExtra("person_id", -1)
        currentPersonName = intent.getStringExtra("person_name") ?: "মানুষ #$currentPersonId"
        title = "মুখ গ্যালারি"

        val gridView = findViewById<GridView>(R.id.photosGridView)

        // ছবিতে একবার চাপ দিলে বড় করে দেখা যাবে
        gridView.setOnItemClickListener { _, _, position, _ ->
            val photo = displayedPhotos.getOrNull(position) ?: return@setOnItemClickListener
            showFullPhoto(photo.imagePath)
        }

        // ছবিতে আঙুল চেপে ধরে রাখলে ভুল গ্রুপ থেকে বাদ দেওয়ার প্রশ্ন আসবে
        gridView.setOnItemLongClickListener { _, _, position, _ ->
            val photo = displayedPhotos.getOrNull(position) ?: return@setOnItemLongClickListener false
            confirmRemovePhoto(photo.imagePath)
            true
        }

        loadPhotos()
    }

    private fun loadPhotos() {
        val nameText = findViewById<TextView>(R.id.personNameText)
        val gridView = findViewById<GridView>(R.id.photosGridView)

        nameText.text = "$currentPersonName — ছবি লোড হচ্ছে..."

        Thread {
            val dao = FaceDatabase.getInstance(this).savedFaceDao()
            val allFaces = runBlocking { dao.getAllFaces() }
            val filtered = allFaces.filter { face ->
                val pid = if (face.personId > 0) face.personId else face.id.toInt()
                pid == currentPersonId
            }

            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (filtered.isEmpty()) {
                    displayedPhotos = emptyList()
                    gridView.adapter = null
                    nameText.text = "$currentPersonName — কোনো ছবি পাওয়া যায়নি"
                } else {
                    displayedPhotos = filtered
                    nameText.text = "$currentPersonName — ${filtered.size} টি ছবি"
                    gridView.adapter = PhotoGridAdapter(filtered)
                }
            }
        }.start()
    }

    private fun confirmRemovePhoto(path: String) {
        AlertDialog.Builder(this)
            .setTitle("ছবি বাদ দেবেন?")
            .setMessage("এই ছবিটা ভুল গ্রুপে থাকলে এখান থেকে বাদ দিতে পারেন।")
            .setPositiveButton("হ্যাঁ, বাদ দিন") { _, _ ->
                Thread {
                    val dao = FaceDatabase.getInstance(this).savedFaceDao()
                    runBlocking { dao.deleteByPath(path) }
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        Toast.makeText(this, "ছবি বাদ দেওয়া হয়েছে", Toast.LENGTH_SHORT).show()
                        loadPhotos()
                    }
                }.start()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showFullPhoto(path: String) {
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
                Thread {
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 8
                    }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        bitmapCache[path] = bitmap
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
