/** Bottom tabs for the five screens, plus a stack for full-screen pages. Owner: screens. */
import React from 'react';
import { StyleSheet, Text } from 'react-native';
import {
  DarkTheme,
  NavigationContainer,
  type Theme,
} from '@react-navigation/native';
import { createBottomTabNavigator } from '@react-navigation/bottom-tabs';
import { createNativeStackNavigator } from '@react-navigation/native-stack';
import DebugScreen from '../screens/DebugScreen';
import DeviceScreen from '../screens/DeviceScreen';
import GesturesScreen from '../screens/GesturesScreen';
import HomeScreen from '../screens/HomeScreen';
import ModesRulesScreen from '../screens/modes/ModesRulesScreen';
import SoundScreen from '../screens/SoundScreen';
import { colors } from '../ui/theme';
import type { RootStackParamList, TabParamList } from './types';

const Tab = createBottomTabNavigator<TabParamList>();
const Stack = createNativeStackNavigator<RootStackParamList>();

const theme: Theme = {
  ...DarkTheme,
  colors: {
    ...DarkTheme.colors,
    primary: colors.accent,
    background: colors.background,
    card: colors.surface,
    text: colors.text,
    border: colors.border,
  },
};

const ICON: Record<keyof TabParamList, string> = {
  Home: '◉',
  Gestures: '☝',
  Sound: '♫',
  Modes: '◧',
  Device: '⚙',
};

const iconStyle = StyleSheet.create({ icon: { fontSize: 18 } }).icon;

function renderIcon(name: keyof TabParamList, color: string) {
  return <Text style={[iconStyle, { color }]}>{ICON[name]}</Text>;
}

function Tabs() {
  return (
    <Tab.Navigator
      screenOptions={({ route }) => ({
        tabBarActiveTintColor: colors.accent,
        tabBarInactiveTintColor: colors.textMuted,
        tabBarIcon: ({ color }) => renderIcon(route.name, color),
      })}
    >
      <Tab.Screen
        name="Home"
        component={HomeScreen}
        options={{ title: 'BudDeck', tabBarLabel: 'Home' }}
      />
      <Tab.Screen name="Gestures" component={GesturesScreen} />
      <Tab.Screen name="Sound" component={SoundScreen} />
      <Tab.Screen
        name="Modes"
        component={ModesRulesScreen}
        options={{ title: 'Modes and rules', tabBarLabel: 'Modes' }}
      />
      <Tab.Screen name="Device" component={DeviceScreen} />
    </Tab.Navigator>
  );
}

export default function RootNavigator() {
  return (
    <NavigationContainer theme={theme}>
      <Stack.Navigator>
        <Stack.Screen
          name="Tabs"
          component={Tabs}
          options={{ headerShown: false }}
        />
        <Stack.Screen
          name="Debug"
          component={DebugScreen}
          options={{ title: 'Debug log' }}
        />
      </Stack.Navigator>
    </NavigationContainer>
  );
}
