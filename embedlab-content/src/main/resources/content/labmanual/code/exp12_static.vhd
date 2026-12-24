library IEEE;
use IEEE.STD_LOGIC_1164.ALL;
use IEEE.NUMERIC_STD.ALL;
entity Pulse_Counter is
    Port ( pulse_in : in  STD_LOGIC;
           rst      : in  STD_LOGIC;
           count_out: out STD_LOGIC_VECTOR(3 downto 0);
           ovf_flag : out STD_LOGIC );
end Pulse_Counter;
architecture Behavioral of Pulse_Counter is
    signal cnt : unsigned(3 downto 0) := (others => '0');
begin
    process(pulse_in, rst)
    begin
        if rst = '1' then
            cnt <= (others => '0');
        elsif rising_edge(pulse_in) then
            cnt <= cnt + 1;
        end if;
    end process;
    count_out <= std_logic_vector(cnt);
    ovf_flag  <= '1' when cnt = "1111" else '0';
end Behavioral;
