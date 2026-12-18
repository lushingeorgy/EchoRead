package com.echoread.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.echoread.app.data.Prefs
import com.echoread.app.databinding.ActivityOnboardingBinding
import com.echoread.app.databinding.ItemOnboardBinding
import android.content.res.ColorStateList

/**
 * First-time visual usage guide: five illustrated pages explaining what the
 * app does, the notification-access permission, app selection, the playback
 * controls and the themes/voices.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var prefs: Prefs

    private data class Page(val image: Int, val title: Int, val desc: Int)

    private val pages = listOf(
        Page(R.drawable.illus_welcome, R.string.onboard1_title, R.string.onboard1_desc),
        Page(R.drawable.illus_permission, R.string.onboard2_title, R.string.onboard2_desc),
        Page(R.drawable.illus_apps, R.string.onboard3_title, R.string.onboard3_desc),
        Page(R.drawable.illus_controls, R.string.onboard4_title, R.string.onboard4_desc),
        Page(R.drawable.illus_theme, R.string.onboard5_title, R.string.onboard5_desc)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs.get(this)

        binding.pager.adapter = OnboardAdapter()
        binding.pager.registerOnPageChangeCallback(object :
            ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                buildDots(position)
                binding.btnNext.setText(
                    if (position == pages.size - 1) R.string.onboard_finish
                    else R.string.onboard_next
                )
            }
        })

        binding.btnNext.setOnClickListener {
            val cur = binding.pager.currentItem
            if (cur < pages.size - 1) {
                binding.pager.setCurrentItem(cur + 1, true)
            } else {
                finishToMain()
            }
        }
        binding.btnCancel.setOnClickListener { finishToMain() }

        buildDots(0)
    }

    private inner class OnboardAdapter :
        RecyclerView.Adapter<OnboardAdapter.VH>() {

        inner class VH(val b: ItemOnboardBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val inflater = LayoutInflater.from(parent.context)
            return VH(ItemOnboardBinding.inflate(inflater, parent, false))
        }

        override fun getItemCount(): Int = pages.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val p = pages[position]
            holder.b.ivImage.setImageResource(p.image)
            holder.b.tvTitle.setText(p.title)
            holder.b.tvDesc.setText(p.desc)

            // Only the permission page shows the "Grant access" button.
            val showGrant = position == 1
            holder.b.btnGrant.visibility = if (showGrant) View.VISIBLE else View.GONE
            if (showGrant) {
                holder.b.btnGrant.setOnClickListener {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }
        }
    }

    private fun buildDots(active: Int) {
        binding.dotsLayout.removeAllViews()
        val size = resources.getDimensionPixelSize(R.dimen.dot_size)
        val margin = size / 2
        for (i in pages.indices) {
            val dot = View(this)
            val lp = LinearLayout.LayoutParams(size, size)
            lp.leftMargin = margin
            lp.rightMargin = margin
            dot.layoutParams = lp
            dot.background = ContextCompat.getDrawable(this, R.drawable.bg_dot)
            dot.backgroundTintList = ColorStateList.valueOf(
                getColor(if (i == active) R.color.dot_active else R.color.dot_inactive)
            )
            binding.dotsLayout.addView(dot)
        }
    }

    private fun finishToMain() {
        prefs.onboardingDone = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}