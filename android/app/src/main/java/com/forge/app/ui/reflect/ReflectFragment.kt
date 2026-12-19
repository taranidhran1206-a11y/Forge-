package com.forge.app.ui.reflect

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.forge.app.databinding.FragmentReflectBinding
import com.forge.app.ui.ForgeViewModelFactory
import com.forge.app.ui.adapters.ReflectionAdapter

class ReflectFragment : Fragment() {

    private var _binding: FragmentReflectBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ReflectViewModel
    private lateinit var reflectionAdapter: ReflectionAdapter

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentReflectBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val factory = ForgeViewModelFactory(requireActivity().application)
        viewModel = ViewModelProvider(this, factory)[ReflectViewModel::class.java]

        setupRecycler()
        setupInput()
        setupReminder()
        observeViewModel()
    }

    /** "Reminder · 21:30 every day": tap the row to change the time, the switch to turn it off or on. */
    private fun setupReminder() {
        val c = requireContext()
        fun draw() {
            val b = _binding ?: return
            val on = ReflectReminder.isOn(c)
            b.tvReflectReminder.text = if (on) "${ReflectReminder.clock(c, ReflectReminder.minuteOfDay(c))} every day" else "Off · no reminder"
            b.btnReflectReminder.text = if (on) "On" else "Off"
            b.btnReflectReminder.setTextColor(if (on) 0xFFFF8A80.toInt() else 0xFFF5F5F5.toInt())
            b.btnReflectReminder.setBackgroundResource(if (on) com.forge.app.R.drawable.bg_chip_on else com.forge.app.R.drawable.bg_chip_neutral)
            b.btnReflectReminder.contentDescription = if (on) "Reminder on, tap to turn off" else "Reminder off, tap to turn on"
        }
        binding.btnReflectReminder.setOnClickListener {
            ReflectReminder.set(c, !ReflectReminder.isOn(c))
            draw()
        }
        binding.rowReflectReminder.setOnClickListener {
            val m = ReflectReminder.minuteOfDay(c)
            android.app.TimePickerDialog(c, com.forge.app.R.style.ForgeDialogTheme, { _, hour, minute ->
                ReflectReminder.set(c, true, hour * 60 + minute)
                draw()
            }, m / 60, m % 60, android.text.format.DateFormat.is24HourFormat(c)).show()
        }
        draw()
    }

    private fun setupRecycler() {
        reflectionAdapter = ReflectionAdapter()
        binding.rvReflections.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = reflectionAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun setupInput() {
        binding.btnSubmitReflection.setOnClickListener {
            val text = binding.etReflection.text.toString().trim()
            if (text.isNotEmpty()) {
                viewModel.submitReflection(text)
                binding.etReflection.text?.clear()
                Toast.makeText(requireContext(), "+15 XP · Reflection logged", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun observeViewModel() {
        viewModel.todayPrompt.observe(viewLifecycleOwner) { prompt ->
            binding.tvReflectPrompt.text = prompt
        }

        viewModel.reflections.observe(viewLifecycleOwner) { reflections ->
            reflectionAdapter.submitList(reflections)
        }

        viewModel.todayReflection.observe(viewLifecycleOwner) { reflection ->
            if (reflection != null) {
                binding.etReflection.setText(reflection.text)
                binding.btnSubmitReflection.text = "Saved"
                binding.etReflection.isEnabled = false
                binding.btnSubmitReflection.isEnabled = false
                binding.tvAlreadyDone.visibility = View.VISIBLE
                binding.tvAlreadyDone.text = "Reflection logged for today"
            } else {
                binding.etReflection.text?.clear()
                binding.btnSubmitReflection.text = "Save reflection"
                binding.etReflection.isEnabled = true
                binding.btnSubmitReflection.isEnabled = true
                binding.tvAlreadyDone.visibility = View.GONE
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
