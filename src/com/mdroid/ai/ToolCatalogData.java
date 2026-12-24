package com.mdroid.ai;

/** Tool catalog: 26 categories, 453 tools (452 unique names;
 *  model_router appears in categories 1 and 25). */
final class ToolCatalogData {
    static final String[] CATEGORIES = {
        "1. Intelligence & Reasoning",
        "2. Memory System",
        "3. File Management",
        "4. Linux Terminal & Ubuntu PRoot",
        "5. Internet & Web Research",
        "6. Browser Automation",
        "7. Programming & Software Development",
        "8. Git & Version Control",
        "9. Android App Development",
        "10. Image Generation & Editing",
        "11. Video & Animation",
        "12. Audio & Voice",
        "13. 3D & Game Development",
        "14. Document & Office",
        "15. Data Analysis & Mathematics",
        "16. Database Management",
        "17. API & External Integration",
        "18. Multi-Agent System",
        "19. Skills & Self-Improvement",
        "20. Auto Repair & Dependency Resolver",
        "21. Automation & Scheduling",
        "22. Android Device Control",
        "23. Cloud & Communication",
        "24. Security & Permission",
        "25. AI Model Management",
        "26. User Interaction",
    };
    static final String[][] TOOLS = {
        {"task_planner", "task_decomposer", "reasoning_engine", "decision_maker", "context_manager", "self_reflection", "error_analyzer", "auto_fix", "result_verifier", "model_router"},
        {"memory_save", "memory_read", "memory_search", "memory_update", "memory_delete", "short_term_memory", "long_term_memory", "semantic_memory", "episodic_memory", "procedural_memory", "project_memory", "user_preferences", "memory_compress", "memory_backup"},
        {"read_file", "write_file", "edit_file", "delete_file", "move_file", "copy_file", "rename_file", "list_directory", "create_directory", "search_files", "search_content", "file_info", "file_diff", "apply_patch", "compress", "extract", "file_convert", "file_backup", "file_restore"},
        {"exec_command", "shell_session", "write_stdin", "read_stdout", "process_list", "process_kill", "background_task", "environment_manager", "package_install", "package_remove", "package_update", "dependency_check", "dependency_resolver", "system_info", "resource_monitor", "permission_check", "runtime_manager", "virtual_environment", "local_server", "log_reader"},
        {"web_search", "web_open", "web_extract", "web_find", "web_scraper", "web_crawler", "download_file", "upload_file", "image_search", "video_search", "news_search", "academic_search", "documentation_search", "github_search", "package_search", "source_verifier", "citation_generator", "deep_research"},
        {"browser_open", "browser_navigate", "browser_click", "browser_type", "browser_scroll", "browser_select", "browser_screenshot", "browser_snapshot", "browser_tabs", "browser_wait", "browser_download", "browser_upload", "browser_evaluate", "browser_console", "browser_close"},
        {"code_generator", "code_editor", "code_executor", "code_interpreter", "code_debugger", "code_refactor", "code_review", "code_formatter", "code_linter", "code_search", "syntax_checker", "unit_test", "integration_test", "build_project", "project_scaffold", "dependency_install", "documentation_generator", "performance_profiler", "preview_app", "hot_reload"},
        {"git_clone", "git_init", "git_status", "git_diff", "git_add", "git_commit", "git_push", "git_pull", "git_branch", "git_merge", "git_checkout", "git_log", "git_restore", "github_api", "create_pull_request", "manage_issues"},
        {"android_project_create", "android_sdk_manager", "gradle_build", "apk_builder", "aab_builder", "apk_signer", "apk_inspector", "manifest_editor", "resource_manager", "android_test", "logcat_reader", "ui_preview"},
        {"image_generate", "image_edit", "image_analyze", "image_resize", "image_crop", "image_rotate", "image_upscale", "image_enhance", "background_remove", "object_remove", "image_inpaint", "image_outpaint", "image_convert", "image_compress", "image_merge", "image_filter", "image_metadata", "image_to_text", "svg_generator", "logo_generator", "thumbnail_generator"},
        {"text_to_video", "image_to_video", "video_generate", "video_analyze", "video_edit", "video_trim", "video_merge", "video_convert", "video_compress", "video_resize", "video_render", "video_preview", "frame_extract", "frame_interpolation", "animation_generator", "motion_generator", "camera_animation", "transition_generator", "visual_effects", "subtitle_generator", "audio_video_sync", "gif_generator", "ffmpeg_executor"},
        {"text_to_speech", "speech_to_text", "voice_record", "voice_detection", "audio_generate", "music_generate", "sound_effect_generate", "audio_edit", "audio_merge", "audio_extract", "audio_convert", "audio_compress", "noise_removal", "audio_normalize", "audio_transcribe", "audio_translate", "audio_playback"},
        {"threejs_engine", "webgl_renderer", "scene_generator", "model_3d_generator", "model_import", "model_export", "gltf_loader", "texture_generator", "material_editor", "shader_generator", "lighting_manager", "camera_controller", "physics_engine", "collision_detection", "character_rigging", "skeletal_animation", "particle_system", "terrain_generator", "game_logic", "game_preview", "game_test", "game_export"},
        {"pdf_reader", "pdf_generator", "pdf_editor", "pdf_merge", "pdf_split", "docx_reader", "docx_generator", "xlsx_reader", "xlsx_generator", "pptx_generator", "csv_manager", "markdown_editor", "html_generator", "ocr", "document_converter", "document_summarizer", "document_translate", "report_generator"},
        {"calculator", "scientific_calculator", "symbolic_math", "equation_solver", "statistics", "data_analysis", "data_cleaning", "data_transform", "data_visualization", "chart_generator", "graph_generator", "table_generator", "dataset_loader", "unit_converter", "currency_converter", "forecast_analysis", "simulation_engine"},
        {"sqlite_manager", "postgresql_client", "mysql_client", "mongodb_client", "vector_database", "database_create", "database_query", "database_update", "database_backup", "database_restore", "schema_generator", "database_migration", "json_manager", "yaml_manager", "xml_manager"},
        {"http_request", "rest_api", "graphql_client", "websocket_client", "webhook_manager", "oauth_manager", "api_key_manager", "api_discovery", "api_tester", "response_parser", "mcp_client", "mcp_server", "plugin_manager", "connector_manager"},
        {"spawn_agent", "delegate_task", "list_agents", "send_agent_message", "wait_agent", "interrupt_agent", "resume_agent", "parallel_execution", "agent_coordinator", "shared_workspace", "shared_memory", "merge_results", "agent_evaluator"},
        {"skill_create", "skill_read", "skill_edit", "skill_delete", "skill_search", "skill_install", "skill_uninstall", "skill_update", "skill_validate", "skill_execute", "skill_registry", "tool_discovery", "tool_registry", "tool_generator", "tool_validator", "tool_installer", "workflow_learning", "experience_library", "solution_memory", "capability_checker"},
        {"detect_missing_module", "detect_missing_binary", "detect_missing_library", "find_package_source", "official_docs_lookup", "package_registry_lookup", "compatibility_check", "architecture_check", "version_resolver", "dependency_tree", "auto_install", "error_diagnosis", "fallback_finder", "retry_execution", "rollback", "repair_verification", "save_solution"},
        {"create_schedule", "update_schedule", "delete_schedule", "task_queue", "task_status", "task_pause", "task_resume", "task_cancel", "recurring_task", "background_worker", "event_listener", "file_watcher", "condition_trigger", "reminder", "notification", "workflow_builder", "checkpoint_save", "checkpoint_restore", "progress_tracker"},
        {"device_info", "battery_status", "storage_info", "network_status", "wifi_status", "clipboard_read", "clipboard_write", "camera_access", "microphone_access", "location_access", "screen_capture", "screen_record", "open_application", "open_settings", "share_file", "notification_reader", "notification_sender", "contacts_manager", "calendar_manager", "alarm_manager", "vibration_control", "accessibility_action"},
        {"email_read", "email_search", "email_draft", "email_send", "google_drive", "google_docs", "google_sheets", "google_calendar", "onedrive", "dropbox", "telegram_bot", "discord_connector", "slack_connector", "cloud_upload", "cloud_download", "cloud_sync", "remote_storage"},
        {"permission_manager", "approval_request", "sandbox_executor", "secret_vault", "android_keystore", "file_encryption", "checksum_verifier", "signature_verifier", "malware_scanner", "dependency_audit", "prompt_injection_guard", "sensitive_data_filter", "audit_log", "resource_limiter", "network_policy", "emergency_stop"},
        {"model_list", "model_download", "model_load", "model_unload", "model_switch", "model_router", "local_inference", "cloud_inference", "embedding_generator", "reranker", "token_counter", "context_compression", "context_window_manager", "temperature_control", "streaming_response", "function_calling", "structured_output", "cost_monitor", "usage_tracker", "provider_fallback"},
        {"ask_user", "request_confirmation", "send_progress", "send_message", "show_preview", "show_image", "show_video", "show_document", "show_code", "show_terminal", "show_diff", "show_table", "show_chart", "file_picker", "directory_picker", "download_result", "cancel_operation", "regenerate_response"},
    };

    static int total() {
        int n = 0;
        for (String[] t : TOOLS) n += t.length;
        return n;
    }
}
