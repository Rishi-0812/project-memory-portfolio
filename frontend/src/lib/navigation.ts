import { Activity, FileText, LayoutDashboard, MessageSquareText, Scale, Settings2, Users } from "lucide-react";

export const navigation = [
  { label: "Overview", href: "/", icon: LayoutDashboard },
  { label: "Documents", href: "/documents", icon: FileText },
  { label: "Ask Project", href: "/ask-project", icon: MessageSquareText },
  { label: "Decisions", href: "/decisions", icon: Scale },
  { label: "Activity", href: "/activity", icon: Activity },
  { label: "Members", href: "/members", icon: Users },
] as const;

export const settingsNavigation = { label: "Settings", href: "/settings", icon: Settings2 } as const;
